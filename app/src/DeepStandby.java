package it.antoniogiudice.ktm690dash;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

final class DeepStandby {
    static final String TAG = "KtmStandby";
    static final int DEFAULT_DELAY = 60;
    static final int MIN_DELAY = 10;
    static final int MAX_DELAY = 3600;
    private static final String LEGACY_TIMER = "it.ktmdashos.powertimer";
    private static final String SNAPSHOT = "snapshot";
    private static final String DEADLINE = "deadline";
    private static final String AOD = "doze_always_on";
    private static final String WIFI_SCAN = "wifi_scan_always_enabled";
    private static final String BLE_SCAN = "ble_scan_always_enabled";
    private static final String[] GLOBAL = {WIFI_SCAN, BLE_SCAN};
    private static final String[] SECURE = {AOD, Settings.Secure.LOCATION_MODE};

    private final Context context;
    private final SharedPreferences prefs;
    private final AlarmManager alarms;

    DeepStandby(Context context) {
        this.context = context.getApplicationContext();
        prefs = context.createDeviceProtectedStorageContext().getSharedPreferences("deep_standby", Context.MODE_PRIVATE);
        alarms = context.getSystemService(AlarmManager.class);
    }

    ComponentName adminComponent() { return new ComponentName(context, StandbyAdmin.class); }
    boolean adminActive() {
        return context.getSystemService(DevicePolicyManager.class).isAdminActive(adminComponent());
    }
    private boolean hasDevicePowerPermission() {
        return context.checkSelfPermission("android.permission.DEVICE_POWER")
                == PackageManager.PERMISSION_GRANTED;
    }

    private void sleepDisplay() {
        if (hasDevicePowerPermission()) {
            PowerManager power = context.getSystemService(PowerManager.class);
            try {
                PowerManager.class.getMethod("goToSleep", long.class)
                        .invoke(power, android.os.SystemClock.uptimeMillis());
                return;
            } catch (ReflectiveOperationException error) {
                if (!adminActive()) throw new IllegalStateException("Spegnimento del display", error);
            }
        }
        context.getSystemService(DevicePolicyManager.class).lockNow();
    }

    boolean enabled() { return prefs.getBoolean("enabled", true); }
    int delay() { return prefs.getInt("delay_seconds", DEFAULT_DELAY); }
    int boot() { return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
    boolean paused() { return prefs.getInt("paused_boot", -2) == boot(); }
    boolean sleeping() { return prefs.contains(SNAPSHOT) && !prefs.getBoolean("restoring", false); }
    boolean hasSnapshot() { return prefs.contains(SNAPSHOT); }
    long lastEntry() { return prefs.getLong("last_entry", 0); }
    long lastWake() { return prefs.getLong("last_wake", 0); }
    String wakeReason() { return prefs.getString("wake_reason", ""); }
    String lastIssue() { return prefs.getString("last_issue", ""); }
    boolean stopAppsEnabled() { return prefs.getBoolean("stop_apps", false); }
    void setStopAppsEnabled(boolean value) {
        prefs.edit().putBoolean("stop_apps", value).remove("last_app_stop").apply();
    }
    String lastAppStop() { return prefs.getString("last_app_stop", ""); }
    boolean inGracePeriod() {
        return enabled() && !paused() && !hasSnapshot() && !prefs.getBoolean("manual_hold", false)
                && PowerMonitor.plugState(context) == 0 && unavailable() == null;
    }

    String unavailable() {
        if (!PowerMonitor.isDefaultHome(context)) return "Imposta KTM DashOS come launcher predefinito.";
        if ((context.getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) == 0
                || context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) {
            return "Serve l’installazione di sistema sul Galaxy.";
        }
        try {
            if (context.getPackageManager().getApplicationInfo(LEGACY_TIMER, 0).enabled) {
                return "Disattiva Timer KTM prima di usare lo standby.";
            }
        } catch (PackageManager.NameNotFoundException absent) {
            // An absent timer cannot compete with this service.
        }
        if (!hasDevicePowerPermission() && !adminActive()) return "Autorizza lo spegnimento del display.";
        if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) return "Autorizza sveglie e promemoria.";
        if (Build.VERSION.SDK_INT >= 31
                && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return "Autorizza l’accesso ai dispositivi nelle vicinanze.";
        }
        return null;
    }

    void setEnabled(boolean value) {
        prefs.edit().putBoolean("enabled", value).apply();
        cancelDeadline();
        if (value) arm();
        PowerMonitor.publishState(context);
    }

    void setDelay(int seconds) {
        if (seconds < MIN_DELAY || seconds > MAX_DELAY) throw new IllegalArgumentException();
        prefs.edit().putInt("delay_seconds", seconds).apply();
        cancelDeadline();
        arm();
        PowerMonitor.publishState(context);
    }

    void setPaused(boolean value) {
        SharedPreferences.Editor edit = prefs.edit();
        if (value) edit.putInt("paused_boot", boot());
        else edit.remove("paused_boot");
        edit.apply();
        cancelDeadline();
        if (!value) arm();
        PowerMonitor.publishState(context);
    }

    private static boolean foregroundDisplayHold;

    void setForegroundDisplayHold(boolean hold) {
        if (foregroundDisplayHold == hold) return;
        foregroundDisplayHold = hold;
        if (hold) cancelDeadline(); else arm();
    }

    void arm() {
        if (foregroundDisplayHold) return;
        if (!enabled() || paused() || hasSnapshot() || prefs.getBoolean("manual_hold", false)
                || PowerMonitor.plugState(context) != 0 || unavailable() != null) return;
        long deadline = prefs.getInt("deadline_boot", -2) == boot() ? prefs.getLong(DEADLINE, 0) : 0;
        if (deadline == 0) {
            deadline = SystemClock.elapsedRealtime() + delay() * 1000L;
            if (!prefs.edit().putLong(DEADLINE, deadline).putInt("deadline_boot", boot()).commit()) return;
        }
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, alarm());
        } catch (SecurityException denied) {
            cancelDeadline();
            issue("Impossibile programmare lo standby", denied);
        }
    }

    private PendingIntent alarm() {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, StandbyAlarm.class),
                PendingIntent.FLAG_IMMUTABLE);
    }

    void cancelDeadline() {
        alarms.cancel(alarm());
        if (prefs.contains(DEADLINE)) prefs.edit().remove(DEADLINE).commit();
    }

    void expire() {
        if (foregroundDisplayHold) return;
        long deadline = prefs.getLong(DEADLINE, 0);
        if (!enabled() || paused() || deadline == 0 || prefs.getInt("deadline_boot", -2) != boot()) return;
        if (SystemClock.elapsedRealtime() < deadline) return;
        enter();
    }

    void powerRestored() {
        cancelDeadline();
        prefs.edit().remove("manual_hold").apply();
        restore("alimentazione USB");
    }

    void screenOff() {
        if (sleeping()) prefs.edit().putBoolean("screen_off", true).apply();
    }

    void screenOn() {
        if (!sleeping() || !prefs.getBoolean("screen_off", false)) return;
        if (PowerMonitor.hasExternalPower(context)) {
            powerRestored();
        } else {
            prefs.edit().putBoolean("manual_hold", true).apply();
            restore("risveglio a batteria");
        }
    }

    void reconcile() {
        if (prefs.getInt("state_boot", -2) != boot()) {
            prefs.edit().putInt("state_boot", boot()).remove("manual_hold").apply();
        }
        if (PowerMonitor.hasExternalPower(context)) powerRestored();
        else if (hasSnapshot() && (prefs.getInt("snapshot_boot", -2) != boot() || !sleeping())) {
            restore("ripristino del servizio");
        } else if (hasSnapshot() && context.getSystemService(PowerManager.class).isInteractive()) {
            // The process may have stopped before the screen event was delivered.
            prefs.edit().putBoolean("manual_hold", true).apply();
            restore("schermo già acceso");
        } else arm();
    }

    @SuppressWarnings("deprecation")
    boolean enter() {
        cancelDeadline();
        if (PowerMonitor.plugState(context) != 0 || hasSnapshot() || unavailable() != null) return false;
        ContentResolver resolver = context.getContentResolver();
        try {
            JSONObject snapshot = new JSONObject();
            for (String key : GLOBAL) remember(snapshot, key, Settings.Global.getString(resolver, key));
            for (String key : SECURE) remember(snapshot, key, Settings.Secure.getString(resolver, key));
            WiredRadios radios = new WiredRadios(context);
            if (radios.saved()) radios.disconnect();
            BluetoothAdapter bluetooth = bluetooth();
            int btState = bluetooth == null ? BluetoothAdapter.STATE_OFF : bluetooth.getState();
            int wifiState = wifi().getWifiState();
            snapshot.put("bluetooth", !radios.manages("bluetooth")
                    && (btState == BluetoothAdapter.STATE_ON || btState == BluetoothAdapter.STATE_TURNING_ON));
            snapshot.put("wifi", !radios.manages("wifi")
                    && (wifiState == WifiManager.WIFI_STATE_ENABLED || wifiState == WifiManager.WIFI_STATE_ENABLING));
            snapshot.put("sync", ContentResolver.getMasterSyncAutomatically());
            if (!prefs.edit().putString(SNAPSHOT, snapshot.toString()).putInt("snapshot_boot", boot())
                    .putBoolean("screen_off", !context.getSystemService(PowerManager.class).isInteractive())
                    .remove("last_issue").remove("last_app_stop").commit()) return false;

            PowerMonitor.publishState(context);
            for (String key : GLOBAL) if (snapshot.has(key)) setGlobal(key, "0");
            for (String key : SECURE) if (snapshot.has(key)) setSecure(key, "0");
            if (snapshot.getBoolean("sync")) ContentResolver.setMasterSyncAutomatically(false);
            if (snapshot.getBoolean("wifi") && !wifi().setWifiEnabled(false)) throw new IllegalStateException("Wi-Fi");
            if (snapshot.getBoolean("bluetooth") && !bluetooth.disable()) throw new IllegalStateException("Bluetooth");
            if (stopAppsEnabled() && PowerMonitor.plugState(context) == 0) {
                String result = StandbyApps.stop(context);
                prefs.edit().putString("last_app_stop", result).apply();
                Log.i(TAG, result);
            }
            if (PowerMonitor.plugState(context) != 0) {
                restore("alimentazione tornata durante l’ingresso");
                return false;
            }
            String sample = sample(context, "entry");
            prefs.edit().putLong("last_entry", System.currentTimeMillis()).putString("entry_sample", sample).commit();
            Log.i(TAG, sample);
            sleepDisplay();
            new AutoShutdown(context).update(false);
            return true;
        } catch (RuntimeException | JSONException error) {
            issue("Ingresso interrotto", error);
            prefs.edit().putBoolean("manual_hold", true).apply();
            restore("errore durante l’ingresso");
            return false;
        }
    }

    private static void remember(JSONObject snapshot, String key, String value) throws JSONException {
        if (!"0".equals(value)) snapshot.put(key, value == null ? JSONObject.NULL : value);
    }

    @SuppressWarnings("deprecation")
    void restore(String reason) {
        if (!hasSnapshot()) return;
        if (!prefs.getBoolean("restoring", false)) {
            String wake = sample(context, "wake");
            Log.i(TAG, "cycle " + prefs.getString("entry_sample", "") + " | " + wake + " reason=" + reason);
            prefs.edit().putBoolean("restoring", true).putLong("last_wake", System.currentTimeMillis())
                    .putString("wake_reason", reason).commit();
        }
        try {
            JSONObject snapshot = new JSONObject(prefs.getString(SNAPSHOT, ""));
            boolean restored = true;
            for (String key : GLOBAL) if (snapshot.has(key)) {
                restored &= attempt(key, () -> {
                    if ("0".equals(Settings.Global.getString(context.getContentResolver(), key))) setGlobal(key, original(snapshot, key));
                });
            }
            for (String key : SECURE) if (snapshot.has(key)) {
                restored &= attempt(key, () -> {
                    if ("0".equals(Settings.Secure.getString(context.getContentResolver(), key))) setSecure(key, original(snapshot, key));
                });
            }
            if (snapshot.getBoolean("sync")) {
                restored &= attempt("sincronizzazione", () -> ContentResolver.setMasterSyncAutomatically(true));
            }
            if (snapshot.getBoolean("wifi")) restored &= attempt("Wi-Fi", () -> {
                int state = wifi().getWifiState();
                if (state != WifiManager.WIFI_STATE_ENABLED && state != WifiManager.WIFI_STATE_ENABLING
                        && !wifi().setWifiEnabled(true)) throw new IllegalStateException("riattivazione rifiutata");
            });
            if (snapshot.getBoolean("bluetooth")) restored &= attempt("Bluetooth", () -> {
                BluetoothAdapter adapter = bluetooth();
                if (adapter == null) throw new IllegalStateException("adattatore assente");
                int state = adapter.getState();
                if (state != BluetoothAdapter.STATE_ON && state != BluetoothAdapter.STATE_TURNING_ON
                        && !adapter.enable()) throw new IllegalStateException("riattivazione rifiutata");
            });
            if (restored) prefs.edit().remove(SNAPSHOT).remove("restoring").remove("screen_off").commit();
        } catch (JSONException invalid) {
            issue("Stato precedente illeggibile", invalid);
        }
        PowerMonitor.publishState(context);
    }

    private boolean attempt(String name, Runnable operation) {
        try {
            operation.run();
            return true;
        } catch (RuntimeException failure) {
            issue("Ripristino " + name, failure);
            return false;
        }
    }

    private static String original(JSONObject snapshot, String key) {
        return snapshot.isNull(key) ? null : snapshot.optString(key);
    }

    private void setGlobal(String key, String value) {
        if (!Settings.Global.putString(context.getContentResolver(), key, value)) throw new IllegalStateException(key);
    }

    private void setSecure(String key, String value) {
        if (!Settings.Secure.putString(context.getContentResolver(), key, value)) throw new IllegalStateException(key);
    }

    private WifiManager wifi() { return context.getSystemService(WifiManager.class); }
    private BluetoothAdapter bluetooth() {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    private void issue(String message, Exception cause) {
        prefs.edit().putString("last_issue", message + " (" + cause.getMessage() + ")").apply();
        Log.w(TAG, message, cause);
    }

    static String sample(Context context, String name) {
        BatteryManager battery = context.getSystemService(BatteryManager.class);
        long real = SystemClock.elapsedRealtime();
        long uptime = SystemClock.uptimeMillis();
        return name + " t=" + real + " u=" + uptime + " wall=" + System.currentTimeMillis()
                + " charge_uah=" + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
                + " level=" + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                + " now_ua=" + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                + " avg_ua=" + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
    }
}
