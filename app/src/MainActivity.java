package it.antoniogiudice.ktm690dash;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Locale;
import java.util.UUID;

import static it.antoniogiudice.ktm690dash.Telemetry.Metric;

public final class MainActivity extends Activity {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final int PEARL = 0xfff4f2ef;
    private static final int MUTED = 0xffb6bdc7;
    private static final int BLACK = 0xff101215;
    private static final int PANEL = 0xff1b1e22;
    private static final int ORANGE = 0xffff852e;
    private static final int GRAY = 0xff424951;
    private static final int PERMISSION = 41;
    private static final int EXPORT_STATS = 42, IMPORT_STATS = 43;
    private static final String ADAPTER = "obd_adapter";
    private static final String RETURN_FROM_SHORTCUT = "it.antoniogiudice.ktm690dash.RETURN_FROM_SHORTCUT";
    private static final long RETRY_DELAY = 5000;
    private static final long RIDE_CHECKPOINT_MS = 5000;
    private static final float CONTROL_SIZE_MM = 9f;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final EnumMap<Metric, Reading> readings = new EnumMap<>(Metric.class);
    private volatile int warningLamps = WarningLamps.DEFAULTS;
    private static final String[] TRIP_KEYS = {"trip", "trip_2"};
    private final TripMeter[] demoTrips = {new TripMeter(0), new TripMeter(0)};
    private final TripMeter[] rideTrips = new TripMeter[TRIP_KEYS.length];
    private RideHistory rideHistory;
    private RideStats.Recorder ride = new RideStats.Recorder();
    private int selectedTrip;
    private String message = "";
    private boolean obdConnected;
    private boolean demo;
    private long demoStart;
    private TextView status;
    private ImageButton connect;
    private DashboardView dashboard;
    private RetroTripGesture retroTripGesture;
    private AppShortcuts appShortcuts;
    private int actionTile = PANEL, obdIdleTile = GRAY, actionStatus = MUTED, actionDemoStatus = ORANGE;
    private DashboardReturnButton returnButton;
    private boolean shortcutActive;
    private Intent pendingShortcut;
    private Connection current;
    private AlertDialog lampDialog;
    private final TextView[] lampCells = new TextView[8];
    private TextView lampStatus, lampRaw;
    private Button lampByteButton;
    private LampFrame lampFrame;
    private long lampAt;
    private int lampByte, lampCount;
    private boolean lampOwnsTrace;
    private final ObdDiagnostics obdDiagnostics = new ObdDiagnostics();
    private final RideChart.Recorder rideChart = new RideChart.Recorder();
    private final ObdTrace obdTrace = new ObdTrace();
    private boolean started;
    private boolean dedicatedHome;
    private boolean powered;
    private boolean grace;
    private boolean inStandby;
    private DeepStandby standby;
    private boolean maintenance;
    private boolean autoConnect = true;
    private final java.util.concurrent.atomic.AtomicBoolean fastReplyBlocked = new java.util.concurrent.atomic.AtomicBoolean();
    private AlertDialog maintenanceMenu;
    private DashUpdates dashUpdates;
    private final Runnable retry = this::connectSavedAdapter;
    private final BroadcastReceiver powerChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                returnButton.hide();
                return;
            }
            if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                syncReturnButton();
                return;
            }
            if (!started) {
                if (!PowerMonitor.hasExternalPower(context)) finishRide(false);
                // The socket may still be active while another app is visible.
                if (dedicatedHome && !isStockBuild()) {
                    dedicatedHome = PowerMonitor.isDefaultHome(context);
                    updatePower();
                    if (!dedicatedHome && current != null) stopSession(true);
                }
                syncReturnButton();
                return;
            }
            updatePower();
            if (PowerMonitor.STANDBY_CHANGED.equals(intent.getAction()) && !inStandby) {
                ui.removeCallbacks(retry);
                connectSavedAdapter();
            }
        }
    };

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (demo) simulate();
            render();
            if (!inStandby) ui.postDelayed(this, 140);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ThemeStore.restoreExport(this, state);
        warningLamps = getPreferences(MODE_PRIVATE).getInt("warning_lamps", WarningLamps.DEFAULTS);
        pollIntervals = readPollIntervals();
        standby = new DeepStandby(this);
        returnButton = new DashboardReturnButton(this, this::returnFromShortcut);
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        for (int i = 0; i < TRIP_KEYS.length; i++) {
            rideTrips[i] = new TripMeter(Double.longBitsToDouble(preferences.getLong(TRIP_KEYS[i], 0)));
        }
        selectedTrip = preferences.getInt("selected_trip", 0) == 1 ? 1 : 0;
        rideHistory = new RideHistory(preferences);
        buildDashboard();
        applyImmersiveMode();
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(PowerMonitor.STANDBY_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerChanges, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(powerChanges, filter);
        if (PowerMonitor.POWER_RESTORED.equals(getIntent().getAction())) markDashboardFrame();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        buildDashboard();
        applyImmersiveMode();
        if (returnButton != null) returnButton.reposition();
    }

    @Override public void onStart() {
        super.onStart();
        started = true;
        dedicatedHome = PowerMonitor.isDefaultHome(this);
        updatePower();
        if (!inStandby) {
            ui.removeCallbacks(refresh);
            ui.post(refresh);
        }
    }

    @Override public void onResume() {
        super.onResume();
        ThemeStore.start(this);
        shortcutActive = false;
        returnButton.hide();
        dedicatedHome = PowerMonitor.isDefaultHome(this);
        if (!isStockBuild()) PowerMonitor.ensureRunning(this);
        updatePower();
        applyImmersiveMode();
        appShortcuts.refresh();
        Intent next = pendingShortcut;
        pendingShortcut = null;
        if (next != null && Settings.canDrawOverlays(this)) launchShortcut(next);
    }

    private void cancelRetroTrip() {
        if (retroTripGesture != null) retroTripGesture.cancel();
        if (dashboard != null) dashboard.clearRetroTripReset();
    }

    @Override public void onPause() {
        cancelRetroTrip();
        ThemeStore.stop(this);
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        if (!focused) cancelRetroTrip();
        super.onWindowFocusChanged(focused);
        if (focused) {
            applyImmersiveMode();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (RETURN_FROM_SHORTCUT.equals(intent.getAction())) {
            restoreImmersive();
        } else if (PowerMonitor.POWER_RESTORED.equals(intent.getAction())
                && PowerMonitor.hasExternalPower(this)) {
            autoConnect = true;
            restoreImmersive();
            if (started) updatePower();
            markDashboardFrame();
        }
    }

    private void markDashboardFrame() {
        View decor = getWindow().getDecorView();
        Runnable record = () -> Log.i(DeepStandby.TAG, "dashboard_frame t=" + SystemClock.elapsedRealtime());
        if (Build.VERSION.SDK_INT >= 29 && decor.isHardwareAccelerated()) {
            decor.getViewTreeObserver().registerFrameCommitCallback(record);
            decor.invalidate();
        } else decor.postOnAnimation(record);
    }

    @Override public void onStop() {
        cancelRetroTrip();
        if (lampDialog != null) lampDialog.dismiss();
        started = false;
        refreshScreenHold();
        ui.removeCallbacks(refresh);
        if (!keepObdInBackground()) {
            ui.removeCallbacks(retry);
            if (current != null) stopSession(standby.sleeping());
        }
        for (TripMeter trip : demoTrips) trip.pause();
        syncReturnButton();
        super.onStop();
    }

    @Override public void onDestroy() {
        ThemeStore.detach(this);
        cancelRetroTrip();
        obdTrace.stop();
        unregisterReceiver(powerChanges);
        returnButton.hide();
        finishRide(false);
        stopSession();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void updatePower() {
        boolean wasPowered = powered;
        boolean wasStandby = inStandby;
        powered = PowerMonitor.hasExternalPower(this);
        inStandby = standby.sleeping();
        grace = dedicatedHome && standby.inGracePeriod();
        if (!powered && wasPowered) finishRide(dedicatedHome);
        refreshScreenHold();
        if (Build.VERSION.SDK_INT >= 27) setTurnScreenOn(dedicatedHome && powered);
        if (inStandby) {
            cancelRetroTrip();
            ui.removeCallbacks(refresh);
            ui.removeCallbacks(retry);
            stopSession(true);
            render();
            return;
        }
        if (wasStandby && started) ui.post(refresh);
        if (powered && !wasPowered) {
            autoConnect = true;
            if (dedicatedHome) restoreImmersive();
        } else if (!powered && wasPowered && dedicatedHome) {
            ui.removeCallbacks(retry);
            if (!demo) stopSession(true);
        }
        connectSavedAdapter();
    }

    @SuppressWarnings("deprecation")
    private void applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(maintenance);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (maintenance) controller.show(WindowInsets.Type.systemBars());
                else controller.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(maintenance ? 0
                    : View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    private void restoreImmersive() {
        if (maintenanceMenu != null) maintenanceMenu.dismiss();
        maintenance = false;
        applyImmersiveMode();
    }

    private void buildDashboard() {
        cancelRetroTrip();
        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout page = column();
        page.setBackgroundColor(BLACK);
        int horizontalPadding = dp(4);
        int verticalPadding = dp(3);
        page.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
        if (Build.VERSION.SDK_INT >= 30) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(horizontalPadding + bars.left, verticalPadding + bars.top,
                        horizontalPadding + bars.right, verticalPadding + bars.bottom);
                return insets;
            });
        } else {
            getWindow().setStatusBarColor(BLACK);
            getWindow().setNavigationBarColor(BLACK);
        }
        setContentView(page);

        dashboard = new DashboardView(this, landscape, this::switchTrip, this::resetTrip);
        final DashboardView builtDashboard = dashboard;
        retroTripGesture = new RetroTripGesture(
                () -> dashboard == builtDashboard && started && !inStandby
                        && builtDashboard.retroTripActive(),
                () -> {
                    builtDashboard.flashRetroTripReset();
                    resetTrip();
                });
        builtDashboard.setRetroTripListener(retroTripGesture);
        builtDashboard.setFrameDrawnListener(obdDiagnostics::frameDrawn);
        ThemeStore.load(this, dashboard);
        page.addView(dashboard, new LinearLayout.LayoutParams(-1, 0, 1));

        status = text(message, 13, MUTED, true);
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        int controlSize = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM,
                CONTROL_SIZE_MM, getResources().getDisplayMetrics()));
        ObdHoldButton obdControl = new ObdHoldButton(this);
        connect = iconAction(obdControl, R.drawable.ic_obd, "Connetti OBD", GRAY, PEARL, this::handleConnect);
        HoldAction.attach(connect, this::showMaintenance, obdControl.holdEffect);
        ImageButton stats = iconAction(R.drawable.ic_stats, "Statistiche", PANEL, PEARL, this::showStats);
        actions.addView(connect, new LinearLayout.LayoutParams(controlSize, controlSize));
        appShortcuts = new AppShortcuts(this, controlSize, dp(4), () -> actionBackground(actionTile), PEARL,
                this::openShortcut);
        LinearLayout.LayoutParams shortcutParams = new LinearLayout.LayoutParams(1, controlSize, 2);
        shortcutParams.leftMargin = dp(4);
        actions.addView(appShortcuts, shortcutParams);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(1, controlSize, 1);
        statusParams.leftMargin = dp(4);
        statusParams.rightMargin = dp(4);
        actions.addView(status, statusParams);
        actions.addView(stats, new LinearLayout.LayoutParams(controlSize, controlSize));
        LinearLayout.LayoutParams toolbarParams = new LinearLayout.LayoutParams(-1, controlSize);
        toolbarParams.topMargin = dp(3);
        page.addView(actions, toolbarParams);
        builtDashboard.setOnPaletteChanged(profile -> recolorActions(profile, page, stats));
        builtDashboard.setOnRetroChanged(retro -> {
            if (retroTripGesture != null) retroTripGesture.cancel();
            render();
        });
        render();
    }

    private void recolorActions(ThemeProfile profile, View page, ImageButton stats) {
        int base = profile == null ? BLACK : profile.background;
        actionTile = profile == null ? PANEL : profile.panelTop;
        obdIdleTile = profile == null ? GRAY : profile.track;
        int icons = actionInk(actionTile);
        page.setBackgroundColor(base);
        stats.setBackground(actionBackground(actionTile));
        stats.setColorFilter(icons);
        appShortcuts.recolor(icons);
        actionStatus = profile == null ? MUTED : actionInk(base);
        int accent = profile == null ? ORANGE : profile.accent;
        actionDemoStatus = ThemeProfile.contrast(accent, base) >= 4.5 ? accent : actionStatus;
        status.setTextColor(demo ? actionDemoStatus : actionStatus);
        recolorObd();
    }

    private static int actionInk(int background) {
        return ThemeProfile.contrast(ThemeProfile.LIGHT_INK, background)
                > ThemeProfile.contrast(PEARL, background) ? ThemeProfile.LIGHT_INK : PEARL;
    }

    private void recolorObd() {
        int tile = obdConnected ? ORANGE : obdIdleTile;
        connect.setColorFilter(actionInk(tile));
        connect.setBackground(actionBackground(tile));
    }

    private void openShortcut(Intent intent) {
        if (isStockBuild()) {
            launchShortcut(intent);
            return;
        }
        if (Settings.canDrawOverlays(this)) {
            launchShortcut(intent);
            return;
        }
        new AlertDialog.Builder(this).setTitle("Tasto di ritorno alla dashboard")
                .setMessage("Per vedere il tasto sopra le altre app, seleziona KTM DashOS nelle impostazioni "
                        + "e abilita la visualizzazione sopra altre app.")
                .setPositiveButton("Impostazioni", (dialog, which) -> {
                    try {
                        pendingShortcut = intent;
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (ActivityNotFoundException | SecurityException unavailable) {
                        pendingShortcut = null;
                        launchShortcut(intent);
                    }
                })
                .setNegativeButton("Apri app", (dialog, which) -> launchShortcut(intent))
                .show();
    }

    private void launchShortcut(Intent intent) {
        shortcutActive = true;
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            shortcutActive = false;
            appShortcuts.refresh();
            showMessage("Questa app non è disponibile.");
        }
    }

    private void syncReturnButton() {
        if (!started && !isStockBuild() && !standby.sleeping() && Settings.canDrawOverlays(this)
                && getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked()
                && (shortcutActive || navigationInForeground())) {
            returnButton.show();
        } else {
            returnButton.hide();
        }
    }

    @SuppressWarnings("deprecation") private boolean navigationInForeground() {
        ActivityManager manager = getSystemService(ActivityManager.class);
        if (manager == null) return false;
        try {
            java.util.List<ActivityManager.RunningTaskInfo> tasks = manager.getRunningTasks(1);
            if (tasks.isEmpty() || tasks.get(0).topActivity == null) return false;
            String slot = OpenAppCycle.slot(tasks.get(0).topActivity.getPackageName());
            return OpenAppCycle.OSM.equals(slot) || OpenAppCycle.MAPS.equals(slot);
        } catch (SecurityException unavailable) {
            return false;
        }
    }

    private void returnFromShortcut() {
        startActivity(new Intent(this, MainActivity.class).setAction(RETURN_FROM_SHORTCUT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void switchTrip() {
        cancelRetroTrip();
        selectedTrip = 1 - selectedTrip;
        getPreferences(MODE_PRIVATE).edit().putInt("selected_trip", selectedTrip).apply();
        render();
    }

    private void resetTrip() {
        (demo ? demoTrips : rideTrips)[selectedTrip].reset();
        if (!demo) saveTrip(false);
        render();
    }

    private boolean isStockBuild() {
        return "it.antoniogiudice.ktm690dash.stock".equals(getPackageName());
    }

    private final DashPanels panels = new DashPanels(this);
    private static final Metric[] DRIVE_METRICS = {
        Metric.RPM, Metric.SPEED, Metric.GEAR, Metric.COOLANT, Metric.INTAKE, Metric.VOLTAGE, Metric.THROTTLE
    };
    private static final String[] DRIVE_LABELS = {
        "Giri motore", "Velocità", "Marcia", "Temperatura liquido", "Temperatura aria", "Tensione batteria", "Apertura gas"
    };
    private volatile PollIntervals pollIntervals = PollIntervals.DEFAULTS;

    private PollIntervals readPollIntervals() {
        PollIntervals value = PollIntervals.DEFAULTS;
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        for (Metric m : Metric.values()) {
            try { value = value.with(m,p.getLong("poll_ms_" + m.name(), value.get(m))); }
            catch (RuntimeException ignored) { /* Default for corrupt or obsolete values. */ }
        }
        return value;
    }

    private void savePollIntervals(PollIntervals value) {
        pollIntervals = value;
        SharedPreferences.Editor edit = getPreferences(MODE_PRIVATE).edit();
        for (Metric m : Metric.values()) edit.putLong("poll_ms_" + m.name(), value.get(m));
        edit.apply();
    }

    private void maintenanceEntry(LinearLayout group, String title, String hint, Runnable action) {
        maintenanceEntry(group,title,hint,null,action);
    }

    private void maintenanceEntry(LinearLayout group, String title, String hint, View quickControl, Runnable action) {
        if(group.getChildCount()>1)panels.divider(group);
        panels.entry(group,title,hint,quickControl,() -> {
            AlertDialog current=maintenanceMenu;
            if(current!=null)current.dismiss();
            action.run();
        });
    }

    private void maintenanceSubmenu(LinearLayout group, String title, String hint, Runnable action) {
        maintenanceSubmenu(group, title, hint, null, action);
    }

    private void maintenanceSubmenu(LinearLayout group, String title, String hint, View quickControl, Runnable action) {
        if (group.getChildCount() > 1) panels.divider(group);
        // Keep the parent dialog and its scroll position under in-app menus.
        panels.entry(group, title, hint, quickControl, action);
    }

    private void showMaintenance() {
        if (!hasWindowFocus() || maintenanceMenu != null) return;
        boolean stock = isStockBuild();
        LinearLayout left=panels.stack(),right=panels.stack();
        LinearLayout dash=panels.card("CRUSCOTTO"), power=panels.card("ALIMENTAZIONE E DATI");
        LinearLayout androidGroup=panels.card("ANDROID E CONNESSIONI"), version=panels.card("VERSIONE");
        maintenanceSubmenu(dash,"Spie","Interruttori e intervalli di lettura OBD",this::showWarningLamps);
        maintenanceSubmenu(dash,"Tema cruscotto","Scegli il tema",
                ThemeStore.quickDayNight(this),() -> ThemeStore.show(this,dashboard));
        if(!stock)maintenanceSubmenu(dash,"Tasto Bixby","Cambio rapido tra le app",this::showBixbySettings);
        maintenanceEntry(dash,"Ripristina dashboard","Torna alla visualizzazione a tutto schermo",this::restoreImmersive);
        maintenanceEntry(dash,demo?"Esci dalla demo":"Modalità demo","Prova con dati simulati",this::toggleDemo);
        if(!stock){
            maintenanceSubmenu(power,"KTM Deep Standby","Risparmio energetico senza alimentazione",this::showStandbySettings);
            maintenanceSubmenu(power,"Schermo sotto carica","Evita l’attenuazione mentre è alimentato",this::showScreenWhilePowered);
        }
        maintenanceSubmenu(power,"Backup generale","Statistiche, temi personali e impostazioni Spie",this::showStatsBackup);
        maintenanceSubmenu(androidGroup,"Diagnostica OBD","Intervalli reali, risposte e visualizzazione",
                () -> ObdDiagnosticsDialog.show(this, obdDiagnostics, demo));
        maintenanceEntry(androidGroup,"Bluetooth","Impostazioni e adattatore OBD",this::openBluetoothSettings);
        maintenanceEntry(androidGroup,"Wi-Fi","Reti e connessione",() -> startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        maintenanceEntry(androidGroup,"Impostazioni Android","Apri le impostazioni del telefono",() -> startActivity(new Intent(Settings.ACTION_SETTINGS)));
        maintenanceEntry(androidGroup,"Mostra barre Android","Visualizza le barre di sistema",() -> {maintenance=true; applyImmersiveMode();});
        if(!stock)maintenanceEntry(androidGroup,"Apri launcher originale","Torna alla schermata Home di Android",this::openOriginalHome);
        LinearLayout updateNotice = panels.stack();
        updateNotice.setVisibility(View.GONE);
        boolean hasUpdates = DashUpdates.supportsPackage(getPackageName());
        if (hasUpdates) {
            if (dashUpdates == null) dashUpdates = new DashUpdates(this);
            version.addView(updateNotice, 1);
            maintenanceSubmenu(version, "Cerca aggiornamenti",
                    stock ? "Controlla le release Global su GitHub" : "Controlla le release su GitHub", dashUpdates::check);
        }
        maintenanceSubmenu(version,"Info","Versione di DashOS e informazioni sulla build",this::showInfo);
        panels.addCard(left,dash);panels.addCard(left,power);
        panels.addCard(right,androidGroup);panels.addCard(right,version);
        maintenanceMenu=panels.open("Manutenzione","Impostazioni del cruscotto e del telefono",panels.columns(left,right),null,null,!stock && !maintenance);
        maintenanceMenu.setOnDismissListener(dialog -> maintenanceMenu=null);
        if (hasUpdates) {
            AlertDialog parent = maintenanceMenu;
            dashUpdates.lookupNotice(available -> {
                if (maintenanceMenu != parent || !parent.isShowing() || available == null) return;
                updateNotice.addView(panels.text("Nuova versione disponibile: " + dashUpdates.noticeVersion(available),
                        13, DashPanels.ORANGE, true));
                LinearLayout controls = panels.row();
                controls.addView(panels.button("Apri aggiornamenti", false, () -> dashUpdates.openNotice(available)));
                controls.addView(panels.button("Ignora questa versione", false, () -> {
                    dashUpdates.ignoreNotice(available);
                    updateNotice.setVisibility(View.GONE);
                }));
                updateNotice.addView(controls);
                updateNotice.setVisibility(View.VISIBLE);
            });
        }
    }

    private void showScreenWhilePowered() {
        android.widget.LinearLayout view = new android.widget.LinearLayout(this);
        view.setOrientation(android.widget.LinearLayout.VERTICAL);
        view.setPadding(dp(24), dp(6), dp(24), dp(12));
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setText("Non attenuare lo schermo sotto carica");
        toggle.setMinHeight(dp(48));
        toggle.setChecked(PowerMonitor.screenWhilePowered(this));
        toggle.setOnCheckedChangeListener((button, checked) ->
                PowerMonitor.setScreenWhilePowered(this, checked));
        view.addView(toggle);
        TextView note = new TextView(this);
        note.setTextSize(13);
        note.setText("Funziona in tutte le app mentre DashOS è il launcher e il telefono è alimentato. "
                + "Non forza la luminosità al massimo. Senza alimentazione torna a valere il timeout di Android.");
        view.addView(note);
        new AlertDialog.Builder(this).setTitle("Schermo sotto carica").setView(view)
                .setPositiveButton("Chiudi", null).show();
    }

    private final class IntervalControl {
        final Metric metric;
        final EditText field;
        final TextView minus,plus;
        boolean refreshing;
        IntervalControl(Metric m,String label) {
            metric=m;
            field=new InlineEditText(MainActivity.this);
            field.setSingleLine(true);field.setTextSize(15);field.setGravity(Gravity.CENTER);
            field.setTextColor(DashPanels.WHITE);
            field.setPadding(dp(3),0,dp(3),0);
            field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            field.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789.,"));
            field.setContentDescription("Intervallo in secondi: "+label);
            field.setHintTextColor(DashPanels.MUTED);
            field.setBackground(panels.shape(DashPanels.BG,DashPanels.DIVIDER,6));
            minus=panels.button("−",false,() -> nudge(-1));
            plus=panels.button("+",false,() -> nudge(1));
            minus.setContentDescription("Riduci intervallo: "+label);
            plus.setContentDescription("Aumenta intervallo: "+label);
            field.setOnFocusChangeListener((v,hasFocus) -> {if(!hasFocus && !refreshing) commit();});
            field.setOnEditorActionListener((v,id,event) -> {
                if(id==android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                        ||(event!=null&&event.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER)){
                    field.clearFocus();return true;
                }
                return false;
            });
            field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            refresh();
        }
        private void commit() {
            if(!field.isEnabled())return;
            String value=field.getText().toString().trim().replace(',','.');
            try {
                long millis=value.isEmpty()&&PollIntervals.allowsAuto(metric)?0L:
                        new java.math.BigDecimal(value).movePointRight(3).longValueExact();
                savePollIntervals(pollIntervals.with(metric,millis));
            } catch (RuntimeException invalid) {
                android.widget.Toast.makeText(MainActivity.this,"Intervallo non valido: "+
                        formatInterval(PollIntervals.minimum(metric))+"–"+
                        formatInterval(PollIntervals.maximum(metric))+" secondi",android.widget.Toast.LENGTH_SHORT).show();
            }
            refresh();
        }
        private void nudge(int direction) {
            if(field.hasFocus())field.clearFocus();
            long old=pollIntervals.get(metric),min=PollIntervals.minimum(metric),max=PollIntervals.maximum(metric);
            long next=old==0?min:old+direction*100;
            if(old==0 && direction<0)return;
            if(next<min && PollIntervals.allowsAuto(metric))next=0;
            else next=Math.max(min,Math.min(max,next));
            savePollIntervals(pollIntervals.with(metric,next));
            refresh();
        }
        void refresh() {
            refreshing=true;
            long v=pollIntervals.get(metric);
            field.setHint(v==0?"Auto":"");
            field.setText(v==0?"":formatInterval(v));
            refreshing=false;
        }
        void enabled(boolean on) {
            field.setEnabled(on);minus.setEnabled(on);plus.setEnabled(on);
            field.setAlpha(on?1:.45f);minus.setAlpha(on?1:.45f);plus.setAlpha(on?1:.45f);
        }
        View view() {
            LinearLayout row=panels.row();
            row.addView(minus);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(65),dp(44));
            lp.leftMargin=dp(5);row.addView(field,lp);
            row.addView(plus);
            return row;
        }
    }

    private static String formatInterval(long ms) {
        return new java.math.BigDecimal(ms).movePointLeft(3).stripTrailingZeros().toPlainString().replace('.',',');
    }

    private void setWarningLamp(int bit,Metric metric,boolean checked) {
        warningLamps=checked?warningLamps | bit:warningLamps & ~bit;
        getPreferences(MODE_PRIVATE).edit().putInt("warning_lamps",warningLamps).apply();
        if(metric!=null)readings.remove(metric);
        render();
    }

    private void showWarningLamps() {
        LinearLayout left=panels.stack(),right=panels.stack(),outer=panels.stack();
        LinearLayout drive=panels.card("DATI DI GUIDA"), lamps=panels.card("SPIE"),other=panels.card("ALTRI VALORI");
        ArrayList<IntervalControl> controls=new ArrayList<>();
        for(int i=0;i<DRIVE_METRICS.length;i++){
            if(i>0)panels.divider(drive);
            LinearLayout row=panels.row();row.setMinimumHeight(dp(49));
            row.addView(panels.text(DRIVE_LABELS[i],14,DashPanels.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
            IntervalControl c=new IntervalControl(DRIVE_METRICS[i],DRIVE_LABELS[i]);controls.add(c);
            row.addView(c.view());drive.addView(row);
        }
        lampRow(lamps,"Motore",WarningLamps.ENGINE,Metric.MIL,controls);
        panels.divider(lamps);lampRow(lamps,"Cavalletto",WarningLamps.SIDESTAND,Metric.SIDESTAND,controls);
        panels.divider(lamps);lampRow(lamps,"Riserva benzina",WarningLamps.FUEL,null,controls);
        for(String s:new String[]{"Trip 1 / 2 · Calcolato","Orologio · Di sistema"}){
            TextView label=panels.text(s,14,DashPanels.MUTED,false);
            label.setPadding(0,dp(9),0,dp(9));other.addView(label);
        }
        panels.addCard(left,drive);panels.addCard(right,lamps);panels.addCard(right,other);
        outer.addView(panels.columns(left,right));
        TextView note=panels.text("Auto legge a ogni ciclo. Intervalli brevi possono rallentare gli altri dati. "+
                "Per tornare ad Auto, svuota il campo. Le impostazioni non cambiano le spie originali della moto.",12,DashPanels.MUTED,false);
        note.setPadding(dp(3),dp(3),dp(3),dp(9));outer.addView(note);
        AlertDialog sheet=panels.open("Spie","Intervalli in secondi  ·  Modifica il numero o usa − e +",outer,"Predefiniti",
                () -> {
                    for(IntervalControl c:controls)if(c.field.hasFocus())c.field.clearFocus();
                    savePollIntervals(PollIntervals.DEFAULTS);for(IntervalControl c:controls)c.refresh();
                });
        sheet.setOnDismissListener(dialog -> {for(IntervalControl c:controls)if(c.field.hasFocus())c.field.clearFocus();});
    }

    private void lampRow(LinearLayout parent,String name,int bit,Metric m,ArrayList<IntervalControl> controls) {
        LinearLayout group=panels.stack(),row=panels.row();
        group.setPadding(0,dp(4),0,dp(4));
        android.widget.Switch toggle=new android.widget.Switch(this);
        toggle.setText(name);toggle.setTextSize(14);toggle.setTextColor(DashPanels.WHITE);toggle.setMinHeight(dp(44));
        toggle.setChecked(WarningLamps.enabled(warningLamps,bit));
        row.addView(toggle,new LinearLayout.LayoutParams(0,-2,1));
        IntervalControl c=m==null?null:new IntervalControl(m,name);
        if(c==null){
            TextView message=panels.text("Segnale non disponibile",11,DashPanels.MUTED,false);
            message.setPadding(dp(8),0,0,0);row.addView(message);
        } else {
            controls.add(c);c.enabled(toggle.isChecked());row.addView(c.view());
        }
        toggle.setOnCheckedChangeListener((button,checked) -> {
            if(c!=null&&c.field.hasFocus())c.field.clearFocus();
            setWarningLamp(bit,m,checked);if(c!=null)c.enabled(checked);
        });
        group.addView(row);parent.addView(group);
    }


    private void showBixbySettings() {
        AccessibilityManager manager = getSystemService(AccessibilityManager.class);
        ComponentName service = new ComponentName(this, BixbySwitchService.class);
        boolean enabled = false;
        for (AccessibilityServiceInfo info :
                manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (service.equals(ComponentName.unflattenFromString(info.getId()))) {
                enabled = true;
                break;
            }
        }
        String message = enabled
                ? "Il servizio Bixby è abilitato. Apri OsmAnd o Google Maps e premi Bixby per passare tra le app aperte."
                : "Il servizio Bixby è disabilitato. Nelle impostazioni di accessibilità, abilita «DashOS · Tasto Bixby».";
        new AlertDialog.Builder(this).setTitle("Tasto Bixby").setMessage(message)
                .setPositiveButton("Accessibilità", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (ActivityNotFoundException unavailable) {
                        showMessage("Impostazioni di accessibilità non disponibili.");
                    }
                })
                .setNegativeButton("Chiudi", null).show();
    }

    private void showStatsBackup() {
        new AlertDialog.Builder(this).setTitle("Backup generale")
                .setMessage("Salva Trip, statistiche, temi personali e tema attivo, spie e intervalli OBD. "
                        + "Non include i log OBD o le impostazioni del telefono. "
                        + "Puoi ripristinare anche i vecchi backup delle sole statistiche.")
                .setPositiveButton("Esporta backup", (d, w) -> openBackupFile(true))
                .setNeutralButton("Ripristina backup", (d, w) -> openBackupFile(false))
                .setNegativeButton("Chiudi", null).show();
    }

    private void openBackupFile(boolean save) {
        if (!save && (demo || (current != null && current.socketConnected) || ride.snapshot().available())) {
            backupResult("Esci dalla demo, se attiva, e concludi il viaggio prima di ripristinare.");
            return;
        }
        Intent intent = new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(save ? "application/json" : "*/*");
        if (save) {
            String date = new java.text.SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.ROOT)
                    .format(new java.util.Date());
            intent.putExtra(Intent.EXTRA_TITLE, "DashOS-backup-" + date + ".json");
        }
        try {
            startActivityForResult(intent, save ? EXPORT_STATS : IMPORT_STATS);
        } catch (ActivityNotFoundException error) {
            backupResult("Il selettore di file non è disponibile.");
        }
    }

    private StatsBackup statsSnapshot() {
        RideStats inProgress = ride.snapshot();
        RideStats last = rideHistory.last();
        RideStats total = rideHistory.total();
        if (inProgress.available()) {
            last = inProgress;
            total = total.plus(inProgress);
        }
        return new StatsBackup(rideTrips[0].kilometres(), rideTrips[1].kilometres(), selectedTrip, last, total);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        ThemeStore.saveExport(this, state);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (ThemeStore.onActivityResult(this,dashboard,requestCode,resultCode,data)) return;
        if (requestCode != EXPORT_STATS && requestCode != IMPORT_STATS) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        boolean save = requestCode == EXPORT_STATS;
        StatsBackup snapshot = save ? fullSnapshot() : null;
        new Thread(() -> {
            try {
                if (save) {
                    snapshot.write(getContentResolver(), uri);
                    ui.post(() -> backupResult("Backup generale salvato."));
                } else {
                    StatsBackup backup = StatsBackup.read(getContentResolver(), uri);
                    ui.post(() -> confirmStatsRestore(backup));
                }
            } catch (IOException | JSONException | SecurityException error) {
                Log.w(DeepStandby.TAG, "Backup generale: operazione non completata", error);
                ui.post(() -> backupResult(save ? "Impossibile salvare il backup."
                        : "File non leggibile o incompatibile. Nessun dato modificato."));
            }
        }, "DashOS-backup").start();
    }

    private StatsBackup fullSnapshot() {
        return statsSnapshot().withSettings(ThemeStore.snapshot(this), pollIntervals, warningLamps);
    }

    private void confirmStatsRestore(StatsBackup backup) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle(backup.full() ? "Ripristina backup generale?" : "Ripristina statistiche?")
                .setMessage((backup.full()
                        ? "Sostituisce Trip, statistiche, temi personali e attivo, impostazioni Spie e intervalli OBD presenti."
                        : "Sostituisce Trip 1, Trip 2, ultimo viaggio e totale storico. Temi e impostazioni non cambiano.")
                        + "\n\nTrip 1: " + decimal(backup.trip1) + " km"
                        + "\nTrip 2: " + decimal(backup.trip2) + " km"
                        + "\nTotale storico: " + decimal(backup.total.kilometres) + " km")
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Ripristina", (d, w) -> {
                    if (demo || (current != null && current.socketConnected) || ride.snapshot().available()) {
                        backupResult("Concludi il viaggio e disconnetti l'OBD prima di ripristinare.");
                        return;
                    }
                    SharedPreferences preferences = getPreferences(MODE_PRIVATE);
                    StatsBackup previous = backup.full() ? fullSnapshot() : statsSnapshot();
                    SharedPreferences.Editor editor = preferences.edit();
                    backup.store(editor, rideHistory);
                    boolean stored = editor.commit();
                    if (stored && backup.full()) stored = ThemeStore.restore(this, backup.themes);
                    if (!stored) {
                        SharedPreferences.Editor rollback = preferences.edit();
                        previous.store(rollback, rideHistory);
                        boolean rolledBack = rollback.commit();
                        if (backup.full()) rolledBack = ThemeStore.restore(this, previous.themes) && rolledBack;
                        backupResult(rolledBack ? "Salvataggio non riuscito. Ripristino annullato."
                                : "Salvataggio non riuscito. Controlla i dati prima di riprovare.");
                        return;
                    }
                    if (backup.full()) {
                        warningLamps = backup.lamps;
                        pollIntervals = backup.intervals;
                        ThemeStore.load(this, dashboard);
                    }
                    ride = new RideStats.Recorder();
                    rideTrips[0] = new TripMeter(backup.trip1);
                    rideTrips[1] = new TripMeter(backup.trip2);
                    selectedTrip = backup.selected;
                    render();
                    backupResult(backup.full() ? "Statistiche, temi e impostazioni Spie ripristinati."
                            : "Statistiche e Trip ripristinati.");
                }).show();
    }

    private void backupResult(String message) {
        if (!isFinishing() && !isDestroyed())
            new AlertDialog.Builder(this).setTitle("Backup generale").setMessage(message)
                    .setPositiveButton("OK", null).show();
    }

    private void showObdTrace() {
        boolean active = obdTrace.active();
        java.io.File last = obdTrace.path();
        String failure = obdTrace.failure();
        String details = active ? "Registrazione in corso: " + last.getName()
                : last == null ? "Registra richieste e risposte grezze, anche durante le riconnessioni."
                : (failure == null ? "Ultimo file: " : failure + ". File parziale: ") + last.getName();
        new AlertDialog.Builder(this).setTitle("Registrazione OBD")
                .setMessage(details)
                .setNegativeButton("Chiudi", null)
                .setPositiveButton(active ? "Ferma" : "Avvia", (dialog, which) -> {
                    if (active) {
                        obdTrace.stop();
                        showMessage("Registro OBD salvato: " + last.getName());
                    } else {
                        try {
                            obdTrace.start(getExternalFilesDir("OBD"));
                            obdTrace.event(current != null && current.socketConnected
                                    ? "STATE CONNECTED" : "STATE WAITING");
                            showMessage("Registrazione OBD attiva.");
                        } catch (IOException error) {
                            obdTrace.stop();
                            showMessage("Registrazione OBD non avviata: " + error.getMessage());
                        }
                    }
                }).show();
    }

    private void showLampCalibration() {
        if (lampDialog != null) return;
        if (demo || current == null || !current.socketConnected) {
            showMessage("Connetti l'OBD con il quadro acceso. Usa la calibrazione solo a moto ferma.");
            return;
        }
        if (!obdTrace.active()) {
            try {
                obdTrace.start(getExternalFilesDir("OBD"));
                lampOwnsTrace = true;
            } catch (IOException error) {
                obdTrace.stop();
                showMessage("Registro non avviato: " + error.getMessage());
                return;
            }
        }
        obdTrace.event("LAMP_BEGIN");
        lampFrame = null;
        lampByte = 0;
        lampCount = 0;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(6), dp(20), dp(10));
        lampStatus = new TextView(this);
        body.addView(lampStatus);
        lampByteButton = new Button(this);
        lampByteButton.setOnClickListener(v -> {
            lampByte = (lampByte + 1) % 8;
            obdTrace.event("LAMP_VIEW_BYTE " + (lampByte + 1));
            refreshLampPanel();
        });
        body.addView(lampByteButton);
        for (int y = 0; y < 2; y++) {
            LinearLayout row = new LinearLayout(this);
            for (int x = 0; x < 4; x++) {
                int i = y * 4 + x;
                TextView label = new TextView(this);
                label.setGravity(Gravity.CENTER);
                label.setPadding(0, dp(7), 0, dp(7));
                lampCells[i] = label;
                row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            }
            body.addView(row);
        }
        lampRaw = new TextView(this);
        lampRaw.setTypeface(Typeface.MONOSPACE);
        body.addView(lampRaw);
        lampDialog = new AlertDialog.Builder(this).setTitle("Calibrazione spie")
                .setView(body)
                .setNegativeButton("Chiudi", null)
                .setPositiveButton("Segna evento", null)
                .create();
        lampDialog.setOnDismissListener(dialog -> {
            lampDialog = null;
            ui.removeCallbacks(lampTick);
            obdTrace.event("LAMP_END");
            if (lampOwnsTrace) obdTrace.stop();
            lampOwnsTrace = false;
        });
        lampDialog.show();
        lampDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> markLampEvent());
        lampTick.run();
    }

    private void markLampEvent() {
        if (lampDialog == null) return;
        String[] names = {"Abbaglianti ON", "Abbaglianti OFF", "Freccia sinistra ON",
                "Freccia sinistra OFF", "Freccia destra ON", "Freccia destra OFF",
                "Stop ON", "Stop OFF", "Altro"};
        String[] ids = {"HIGH_ON", "HIGH_OFF", "LEFT_ON", "LEFT_OFF", "RIGHT_ON", "RIGHT_OFF",
                "BRAKE_ON", "BRAKE_OFF", "OTHER"};
        new AlertDialog.Builder(this).setTitle("Segna evento nel registro")
                .setItems(names, (dialog, index) -> {
                    if (lampDialog != null) obdTrace.event("LAMP_MARK " + ids[index]);
                }).setNegativeButton("Annulla", null).show();
    }

    private void refreshLampPanel() {
        if (lampDialog == null) return;
        boolean fresh = lampFrame != null && current != null
                && SystemClock.elapsedRealtime() - lampAt <= 3000;
        lampByteButton.setText("Byte " + (lampByte + 1) + " / 8 · cambia");
        String state = fresh ? "Messaggi ricevuti: " + lampCount
                : "Nessun dato CAN recente. Attendi con l'OBD collegato.";
        if (!obdTrace.active()) state += "\nRegistro interrotto.";
        lampStatus.setText("Solo da fermo. Nessuna spia è ancora associata a un comando.\n" + state);
        lampRaw.setText(fresh ? lampFrame.raw() : "CAN 129: -");
        for (int i = 0; i < lampCells.length; i++) {
            boolean on = fresh && lampFrame.on(lampByte, i);
            String label = lampByte == 0 && i == 3 ? "Spia 4 · Frizione" : "Spia " + (lampByte * 8 + i + 1);
            lampCells[i].setText(label + "\n" + (!fresh ? "-" : on ? "ON" : "OFF"));
            lampCells[i].setTextColor(on ? ORANGE : GRAY);
        }
    }

    private final Runnable lampTick = new Runnable() {
        @Override public void run() {
            if (lampDialog == null) return;
            refreshLampPanel();
            ui.postDelayed(this, 250);
        }
    };

    @SuppressWarnings("deprecation")
    private void showInfo() {
        String version;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException unavailable) {
            version = "-";
        }
        new AlertDialog.Builder(this).setTitle("KTM DashOS")
                .setMessage("Versione " + version + "\n" + getString(R.string.release_date))
                .setPositiveButton("Chiudi", null).show();
    }

    private void showStats() {
        RideStats last=demo?new RideStats(128.4,8_520_000,112):rideHistory.last();
        RideStats total=demo?new RideStats(2486.7,176_160_000,150):rideHistory.total();
        LinearLayout left=panels.stack(),right=panels.stack(),body=panels.stack();
        LinearLayout lastCard=statsCard("Ultimo viaggio",last);
        panels.divider(lastCard);
        panels.entry(lastCard,"Grafico ultimo viaggio",demo?"Dati simulati":"Velocità, giri e temperatura liquido",
                () -> RideChartDialog.show(this, demo ? RideChart.demo() : RideChart.load(getPreferences(MODE_PRIVATE)), demo));
        panels.addCard(left,lastCard);
        panels.addCard(right,statsCard("Totale storico",total));
        body.addView(panels.columns(left,right));
        TextView note=panels.text(demo?"Dati simulati":last.available()?"Viaggi conclusi":"Nessun viaggio concluso",12,DashPanels.MUTED,false);
        note.setPadding(dp(6),dp(3),dp(6),dp(6));body.addView(note);
        panels.open("Statistiche","Riepilogo dei viaggi conclusi",body,null,null);
    }

    private LinearLayout statsCard(String title,RideStats data) {
        LinearLayout card=panels.card(title);
        statsValue(card,"DISTANZA",distanceStat(data),panels.wide()?39:34);
        panels.divider(card);
        statsValue(card,"DURATA",durationStat(data),25);
        panels.divider(card);
        LinearLayout speeds=panels.row();
        LinearLayout average=panels.stack(),max=panels.stack();
        statsValue(average,"VELOCITÀ MEDIA",speedStat(data,false),20);
        statsValue(max,"VELOCITÀ MASSIMA",speedStat(data,true),20);
        speeds.addView(average,new LinearLayout.LayoutParams(0,-2,1));
        speeds.addView(max,new LinearLayout.LayoutParams(0,-2,1));
        card.addView(speeds);return card;
    }

    private void statsValue(LinearLayout group,String title,String value,int size) {
        TextView label=panels.text(title,11,DashPanels.MUTED,true);
        label.setPadding(0,dp(8),0,0);group.addView(label);
        TextView number=panels.text(value,size,DashPanels.WHITE,true);
        number.setPadding(0,0,0,dp(8));group.addView(number);
    }


    private static String speedStat(RideStats stats, boolean maximum) {
        if (!stats.available()) return "-";
        return (maximum ? Long.toString(Math.round(stats.topSpeed)) : decimal(stats.averageSpeed())) + " km/h";
    }

    private static String distanceStat(RideStats stats) {
        return stats.available() ? String.format(Locale.ITALY, "%,.1f km", stats.kilometres) : "-";
    }

    private static String durationStat(RideStats stats) {
        if (!stats.available()) return "-";
        long seconds = stats.durationMs / 1000;
        if (seconds < 3600) return (seconds / 60) + " min " + (seconds % 60) + " s";
        return (seconds / 3600) + " h " + (seconds / 60 % 60) + " min";
    }

    private void showStandbySettings() {
        String setup = standby.unavailable();
        AutoShutdown shutdown = new AutoShutdown(this);
        String[] labels = {
                standby.enabled() ? "Disattiva standby automatico" : "Attiva standby automatico",
                "Ritardo di standby (" + standby.delay() + " s)",
                standby.paused() ? "Ripristina standby automatico" : "Sospendi fino al prossimo riavvio",
                "Entra subito in standby",
                "Diagnostica",
                "Configurazione dello standby",
                standby.stopAppsEnabled() ? "Disattiva arresto app in standby" : "Attiva arresto app in standby",
                shutdown.timerMinutes() == 0 ? "Spegni dopo (disattivato)"
                        : "Spegni dopo (" + shutdown.timerMinutes() + " min senza USB)",
                "Soglia batteria in standby (" + shutdown.lowBatteryPercent() + "%)"
        };
        new AlertDialog.Builder(this).setTitle("KTM Deep Standby")
                .setItems(labels, (dialog, choice) -> {
                    switch (choice) {
                        case 0: standby.setEnabled(!standby.enabled()); break;
                        case 1: editStandbyDelay(); break;
                        case 2: standby.setPaused(!standby.paused()); break;
                        case 3:
                            if (setup != null) showMessage(setup);
                            else if (PowerMonitor.plugState(this) != 0) showMessage("Scollega l'alimentazione per entrare in standby.");
                            else if (!standby.enter()) showMessage("Ingresso in standby interrotto. Consulta la diagnostica.");
                            break;
                        case 4: showStandbyDiagnostics(setup); break;
                        case 5: configureStandby(); break;
                        case 6: toggleStandbyAppStop(); break;
                        case 7:
                            editStandbyNumber("Spegni dopo (0 = disattivato)", "Minuti senza alimentazione USB. La nuova durata vale dal prossimo scollegamento.",
                                    shutdown.timerMinutes(), ShutdownSettings.MIN_MINUTES, ShutdownSettings.MAX_MINUTES,
                                    shutdown::setTimerMinutes);
                            break;
                        case 8:
                            editStandbyNumber("Soglia batteria in standby", "Percentuale. Sotto questa soglia il Galaxy si spegne se è in Deep Standby, con schermo spento e senza alimentazione.",
                                    shutdown.lowBatteryPercent(), ShutdownSettings.MIN_PERCENT, ShutdownSettings.MAX_PERCENT,
                                    shutdown::setLowBatteryPercent);
                            break;
                    }
                })
                .setNegativeButton("Chiudi", null)
                .show();
    }

    private void editStandbyNumber(String title, String help, int value, int min, int max,
                                   java.util.function.IntConsumer onSave) {
        EditText input = new InlineEditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(Integer.toString(value));
        input.selectAll();
        AlertDialog.Builder form = new AlertDialog.Builder(this).setTitle(title);
        if (help != null) form.setMessage(help + "\nValore da " + min + " a " + max + ".");
        AlertDialog dialog = form
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Salva", null)
                .create();
        dialog.setView(input, dp(22), dp(2), dp(22), dp(4));
        dialog.setOnDismissListener(dismissed -> {
            if (!isFinishing() && !isDestroyed()) showStandbySettings();
        });
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                onSave.accept(Integer.parseInt(input.getText().toString().trim()));
                dialog.dismiss();
            } catch (IllegalArgumentException invalid) {
                input.setError("Inserisci un valore da " + min + " a " + max + ".");
            }
        }));
        InlineEditText.showDialog(dialog);
    }

    private void toggleStandbyAppStop() {
        if (standby.stopAppsEnabled()) {
            standby.setStopAppsEnabled(false);
        } else if (!StandbyApps.permitted(this)) {
            showMessage("L'arresto app richiede l'aggiornamento di sistema di KTM DashOS.");
        } else {
            new AlertDialog.Builder(this).setTitle("Arresta le app in standby")
                    .setMessage("Lo standby chiude le app installate dall'utente, inclusa la navigazione. "
                            + "Android annulla le attività pianificate delle app arrestate. "
                            + "Dopo il risveglio, riapri le app che ti servono.")
                    .setNegativeButton("Annulla", null)
                    .setPositiveButton("Attiva", (dialog, button) -> standby.setStopAppsEnabled(true))
                    .show();
        }
    }

    private void editStandbyDelay() {
        editStandbyNumber("Ritardo in secondi (10-3600)", null, standby.delay(), 10, 3600,
                standby::setDelay);
    }

    private void showStandbyDiagnostics(String setup) {
        String message = (setup == null ? "Configurazione pronta" : setup)
                + "\nUltimo ingresso  " + formatStandbyDate(standby.lastEntry())
                + "\nUltimo risveglio  " + formatStandbyDate(standby.lastWake())
                + "\n" + standby.wakeReason();
        if (!standby.lastIssue().isEmpty()) message += "\n" + standby.lastIssue();
        if (!standby.lastAppStop().isEmpty()) message += "\n" + standby.lastAppStop();
        if (!WiredRadios.canChangeAirplane(this)) {
            message += "\nModalità aereo automatica indisponibile su questa ROM.";
        }
        showMessage(message);
    }

    private String formatStandbyDate(long time) {
        return time == 0 ? "-" : java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(time));
    }

    private void configureStandby() {
        String setup = standby.unavailable();
        if (setup == null) {
            showMessage("KTM Deep Standby è pronto.");
        } else if (setup.equals("Autorizza lo spegnimento del display.")) {
            startActivityForResult(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, standby.adminComponent())
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "KTM DashOS usa questo permesso per spegnere il display in standby."), 42);
        } else if (Build.VERSION.SDK_INT >= 31 && setup.equals("Autorizza sveglie e promemoria.")) {
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName())));
        } else if (setup.equals("Autorizza l'accesso ai dispositivi nelle vicinanze.")) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 43);
        } else showMessage(setup);
    }

    private void openOriginalHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ComponentName fallback = null;
        for (ResolveInfo entry : getPackageManager().queryIntentActivities(home, 0)) {
            String packageName = entry.activityInfo.packageName;
            if (getPackageName().equals(packageName)
                    || (entry.activityInfo.applicationInfo.flags
                    & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0) continue;
            ComponentName component = new ComponentName(packageName, entry.activityInfo.name);
            if ("foundation.e.blisslauncher".equals(packageName)) {
                fallback = component;
                break;
            }
            if (fallback == null && !"com.android.settings".equals(packageName)) fallback = component;
        }
        if (fallback != null) {
            try {
                startActivity(home.setComponent(fallback).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                // The alternate launcher may have been disabled since it was resolved.
            }
        }
        startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
    }

    private void handleConnect() {
        if (current != null) {
            autoConnect = false;
            ui.removeCallbacks(retry);
            finishRide(false);
            stopSession();
            render();
            return;
        }
        if (!hasBluetoothPermission()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, PERMISSION);
            return;
        }
        chooseAdapter();
    }

    private boolean hasBluetoothPermission() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private BluetoothAdapter bluetoothAdapter() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    private boolean keepObdInBackground() {
        return RidePowerPolicy.keepObdInBackground(dedicatedHome && !isStockBuild(), powered, inStandby);
    }

    private void connectSavedAdapter() {
        if ((!started && !keepObdInBackground()) || !dedicatedHome || !powered || inStandby || !autoConnect || current != null
                || demo || !hasBluetoothPermission()) return;
        String address = getPreferences(MODE_PRIVATE).getString(ADAPTER, null);
        if (address == null) return;
        BluetoothAdapter adapter = bluetoothAdapter();
        if (adapter != null && adapter.isEnabled()) {
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                if (address.equals(device.getAddress())) {
                    startSession(device);
                    return;
                }
            }
        }
        scheduleRetry();
    }

    private void scheduleRetry() {
        ui.removeCallbacks(retry);
        if ((started || keepObdInBackground()) && dedicatedHome && powered && !inStandby && autoConnect) {
            ui.postDelayed(retry, RETRY_DELAY);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(request, permissions, result);
        if (request != PERMISSION) return;
        if (result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED) {
            chooseAdapter();
        } else showMessage("Consenti l'accesso ai dispositivi nelle vicinanze per collegare l'OBD.");
    }

    private void chooseAdapter() {
        BluetoothAdapter adapter = bluetoothAdapter();
        if (adapter == null) {
            showMessage("Questo dispositivo non dispone di Bluetooth.");
            return;
        }
        if (!adapter.isEnabled()) {
            showBluetoothSettings("Attiva il Bluetooth e associa l'adattatore OBD.");
            return;
        }

        ArrayList<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
        devices.removeIf(device -> device.getType() == BluetoothDevice.DEVICE_TYPE_LE);
        if (devices.isEmpty()) {
            showBluetoothSettings("Associa prima l'adattatore Bluetooth Classic nelle impostazioni Android.");
            return;
        }
        devices.sort(Comparator.comparing(MainActivity::deviceName, String.CASE_INSENSITIVE_ORDER));
        String[] choices = devices.stream()
                .map(device -> deviceName(device) + " · " + device.getAddress())
                .toArray(String[]::new);
        new AlertDialog.Builder(this)
                .setTitle("Adattatore OBD associato")
                .setItems(choices, (dialog, index) -> {
                    BluetoothDevice device = devices.get(index);
                    getPreferences(MODE_PRIVATE).edit().putString(ADAPTER, device.getAddress()).apply();
                    autoConnect = true;
                    startSession(device);
                })
                .setNegativeButton("Annulla", null)
                .setNeutralButton("Bluetooth", (dialog, which) -> openBluetoothSettings())
                .show();
    }

    private static String deviceName(BluetoothDevice device) {
        String name = device.getName();
        return name == null || name.isEmpty() ? "Dispositivo Bluetooth" : name;
    }

    private void showBluetoothSettings(String prompt) {
        new AlertDialog.Builder(this).setMessage(prompt)
                .setPositiveButton("Apri Bluetooth", (dialog, which) -> openBluetoothSettings())
                .setNegativeButton("Annulla", null).show();
    }

    private void openBluetoothSettings() {
        startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
    }

    private void showMessage(String text) {
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK", null).show();
    }

    private void startSession(BluetoothDevice device) {
        ui.removeCallbacks(retry);
        stopSession();
        Connection session = new Connection(device);
        current = session;
        message = "Collegamento Bluetooth.";
        readings.clear();
        session.worker.start();
        ui.postDelayed(() -> {
            if (current == session && !session.socketConnected) {
                stopSession();
                message = "Connessione Bluetooth scaduta";
                render();
                scheduleRetry();
            }
        }, 14000);
        render();
    }

    private void stopSession() {
        stopSession(false);
    }

    private void stopSession(boolean flush) {
        Connection session = current;
        current = null;
        obdDiagnostics.connectionBoundary();
        if (session != null) {
            session.cancel();
            if (powered) rideChart.sample(SystemClock.elapsedRealtime(), null, null, null);
            saveSession(session, flush);
        } else if (flush) {
            saveTrip(true);
        }
        for (TripMeter trip : rideTrips) trip.pause();
        ride.pause();
        demo = false;
        obdConnected = false;
        readings.clear();
        message = "";
    }

    private final class Connection {
        final BluetoothDevice device;
        final Thread worker;
        final long startedAt = System.currentTimeMillis();
        long lastCheckpoint;
        volatile BluetoothSocket socket;
        volatile boolean socketConnected;

        Connection(BluetoothDevice device) {
            this.device = device;
            worker = new Thread(this::run, "KTM OBD");
        }

        void run() {
            try (BluetoothSocket active = device.createRfcommSocketToServiceRecord(SPP)) {
                socket = active;
                if (Thread.currentThread().isInterrupted()) return;
                active.connect();
                socketConnected = true;
                obdTrace.event("CONNECTED");
                Log.i(DeepStandby.TAG, "obd_socket t=" + SystemClock.elapsedRealtime());
                ui.post(() -> {
                    if (current != this) return;
                    obdConnected = true;
                    message = "";
                    render();
                });
                new ObdSession(active.getInputStream(), active.getOutputStream(), new ObdSession.Listener() {
                    @Override public void diagnostic(Metric metric, long startedMs, long decodedMs,
                                                     ObdDiagnostics.Result result) {
                        ui.post(() -> {
                            if (current == Connection.this) obdDiagnostics.completed(metric, startedMs, decodedMs, result);
                        });
                    }

                    @Override public void reading(Metric metric, Double value, String source) {
                        long timestamp = SystemClock.elapsedRealtime();
                        long enqueued = ObdDiagnostics.now();
                        ui.post(() -> {
                            if (current != Connection.this) return;
                            if (metric == Metric.MIL && !WarningLamps.enabled(warningLamps, WarningLamps.ENGINE)
                                    || metric == Metric.SIDESTAND && !WarningLamps.enabled(warningLamps, WarningLamps.SIDESTAND)) return;
                            readings.put(metric, new Reading(value, source, timestamp, enqueued));
                            if (metric == Metric.SPEED) recordSpeed(Connection.this, value, timestamp);
                            if (started && (metric == Metric.RPM || metric == Metric.SPEED
                                    || metric == Metric.MIL || metric == Metric.SIDESTAND)) render();
                        });
                    }

                    @Override public void frame(LampFrame frame) {
                        ui.post(() -> {
                            if (current != Connection.this || lampDialog == null) return;
                            lampFrame = frame;
                            lampAt = SystemClock.elapsedRealtime();
                            lampCount++;
                            obdTrace.event("LAMP_SAMPLE " + frame.raw());
                            refreshLampPanel();
                        });
                    }

                    @Override public void status(String label) {
                        ui.post(() -> {
                            if (current != Connection.this) return;
                            boolean live = label.equals("Dati in diretta");
                            message = live ? "" : label;
                            if (live) Log.i(DeepStandby.TAG, "obd_data t=" + SystemClock.elapsedRealtime());
                            render();
                        });
                    }
                }, obdTrace, fastReplyBlocked, () -> warningLamps, () -> pollIntervals).run();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (IOException | SecurityException error) {
                obdTrace.event("CONNECTION_ERROR " + error.getClass().getSimpleName());
                String reason = socketConnected ? error.getMessage()
                        : "Collegamento fallito. Verifica l'adattatore Bluetooth Classic.";
                ui.post(() -> {
                    if (current != this) return;
                    stopSession();
                    message = reason == null ? "Connessione interrotta" : reason;
                    render();
                    scheduleRetry();
                });
            } finally {
                obdTrace.event("SESSION_END");
            }
        }

        void cancel() {
            worker.interrupt();
            BluetoothSocket active = socket;
            if (active != null) {
                try {
                    active.close();
                } catch (IOException ignored) {
                    // The socket is already unusable.
                }
            }
        }
    }

    private void toggleDemo() {
        boolean wasDemo = demo;
        if (!wasDemo) finishRide(false);
        stopSession();
        if (!wasDemo) {
            demo = true;
            for (TripMeter trip : demoTrips) trip.reset();
            demoStart = SystemClock.elapsedRealtime();
            message = "Demo · dati simulati";
            simulate();
        } else connectSavedAdapter();
        render();
    }

    private void simulate() {
        long now = SystemClock.elapsedRealtime();
        double seconds = (now - demoStart) / 1000.0;
        DemoDrive.Sample sample = DemoDrive.sample(seconds);
        putDemo(Metric.GEAR, sample.gear, now);
        putDemo(Metric.SPEED, sample.speed, now);
        putDemo(Metric.RPM, sample.rpm, now);
        int phase = (int) (seconds / 8) % 4;
        putDemo(Metric.COOLANT, phase == 0 ? 65 : phase == 3 ? 102 : 86, now);
        putDemo(Metric.INTAKE, phase == 0 ? 12 : phase == 1 ? 20 : phase == 2 ? 24 : 31, now);
        putDemo(Metric.THROTTLE, sample.throttle, now);
        putDemo(Metric.VOLTAGE, 13.8 + 0.3 * sample.load, now);
    }

    private void putDemo(Metric metric, double value, long now) {
        readings.put(metric, new Reading(value, metric == Metric.GEAR ? "Simulata" : metric.unit, now));
        if (metric == Metric.SPEED) {
            for (TripMeter trip : demoTrips) trip.sample(value, now);
        }
    }

    private void refreshScreenHold() {
        boolean live = started && !inStandby && (demo || obdConnected);
        if (!isStockBuild()) standby.setForegroundDisplayHold(live);
        boolean keep = !inStandby && (powered || grace || live);
        boolean flag = (getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
        if (keep && !flag) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else if (!keep && flag) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void render() {
        refreshScreenHold();
        if (!message.contentEquals(status.getText())) status.setText(message);
        status.setTextColor(demo ? actionDemoStatus : actionStatus);
        String connectionAction = current != null ? "Disconnetti OBD" : "Connetti OBD";
        if (!connectionAction.contentEquals(connect.getContentDescription())) {
            connect.setContentDescription(connectionAction);
            connect.setTooltipText(connectionAction);
        }
        if (!Boolean.valueOf(obdConnected).equals(connect.getTag())) {
            connect.setTag(obdConnected);
            recolorObd();
        }
        long now = SystemClock.elapsedRealtime();
        Double voltage = freshValue(Metric.VOLTAGE, now);
        Double rpm = freshValue(Metric.RPM, now);
        Double mil = freshValue(Metric.MIL, now);
        Double stand = freshValue(Metric.SIDESTAND, now);
        boolean adapterVoltage = voltage != null && !"V".equals(readings.get(Metric.VOLTAGE).source);
        int demoPhase = demo ? (int) (((now - demoStart) / 8000) % 4) : 0;
        String time = android.text.format.DateFormat.getTimeFormat(this)
                .format(new java.util.Date());
        double tripKm = (demo ? demoTrips : rideTrips)[selectedTrip].kilometres();
        if (!demo) {
            for (Metric metric : ObdDiagnostics.METRICS) {
                Reading latest = readings.get(metric);
                if (latest != null) obdDiagnostics.applied(metric, freshValue(metric, now) != null, latest.diagnosticStamp);
            }
        }
        dashboard.update(rpm, freshValue(Metric.THROTTLE, now),
                display(Metric.SPEED, now), display(Metric.GEAR, now), freshValue(Metric.COOLANT, now),
                display(Metric.VOLTAGE, now), adapterVoltage, freshValue(Metric.INTAKE, now),
                demo ? Boolean.valueOf(demoPhase == 3) : Telemetry.engineLamp(obdConnected, rpm, mil),
                demo ? Boolean.valueOf(demoPhase == 2) : stand == null ? null : Boolean.valueOf(stand > 0),
                demo ? Boolean.valueOf(demoPhase == 3) : null, warningLamps,
                decimal(tripKm), tripKm == 0d,
                time, selectedTrip + 1);
    }

    private Double freshValue(Metric metric, long now) {
        Reading reading = readings.get(metric);
        if (reading == null || (metric == Metric.GEAR && !demo && !obdConnected)) return null;
        long age=now-reading.time;
        return age>=0 && age<=(demo?PollIntervals.DEFAULTS:pollIntervals).freshFor(metric)?reading.value:null;
    }

    private String display(Metric metric, long now) {
        Double value = freshValue(metric, now);
        if (value == null) return "-";
        if (metric == Metric.GEAR && value == 0) return "N";
        if (metric == Metric.VOLTAGE) return decimal(value);
        return Long.toString(Math.round(value));
    }

    private static String decimal(double value) {
        return String.format(Locale.ITALY, "%.1f", value);
    }

    private void recordSpeed(Connection session, Double value, long timestamp) {
        for (TripMeter trip : rideTrips) trip.sample(value, timestamp);
        ride.sample(value, timestamp);
        rideChart.sample(timestamp, value, freshValue(Metric.RPM, timestamp), freshValue(Metric.COOLANT, timestamp));
        if (timestamp - session.lastCheckpoint < RIDE_CHECKPOINT_MS && session.lastCheckpoint != 0) return;
        RideStats stats = ride.snapshot();
        if (!stats.available()) return;
        SharedPreferences.Editor editor = tripEditor();
        rideHistory.checkpoint(editor, stats);
        editor.apply();
        session.lastCheckpoint = timestamp;
    }

    private void saveTrip(boolean flush) {
        persist(tripEditor(), flush);
    }

    private SharedPreferences.Editor tripEditor() {
        SharedPreferences.Editor editor = getPreferences(MODE_PRIVATE).edit();
        for (int i = 0; i < TRIP_KEYS.length; i++) {
            editor.putLong(TRIP_KEYS[i], Double.doubleToLongBits(rideTrips[i].kilometres()));
        }
        return editor;
    }

    private static void persist(SharedPreferences.Editor editor, boolean flush) {
        if (flush) editor.commit();
        else editor.apply();
    }

    private void finishRide(boolean flush) {
        RideStats stats = ride.snapshot();
        ride = new RideStats.Recorder();
        SharedPreferences.Editor editor = tripEditor();
        rideHistory.finish(editor, stats);
        rideChart.finish(editor, stats.available());
        if (stats.available()) persist(editor, flush);
    }

    private void saveSession(Connection session, boolean flush) {
        SharedPreferences.Editor editor = tripEditor();
        if (powered) rideHistory.checkpoint(editor, ride.snapshot());
        else {
            RideStats stats = ride.snapshot();
            rideHistory.finish(editor, stats);
            rideChart.finish(editor, stats.available());
            ride = new RideStats.Recorder();
        }
        if (!readings.isEmpty()) {
            try {
                JSONObject snapshot = new JSONObject();
                snapshot.put("startedAt", session.startedAt);
                snapshot.put("endedAt", System.currentTimeMillis());
                snapshot.put("tripKm", rideTrips[0].kilometres());
                JSONObject metrics = new JSONObject();
                long now = SystemClock.elapsedRealtime();
                for (Metric metric : readings.keySet()) {
                    Double value = freshValue(metric, now);
                    if (value == null) continue;
                    JSONObject sample = new JSONObject();
                    sample.put("value", value);
                    sample.put("source", readings.get(metric).source);
                    metrics.put(metric.name(), sample);
                }
                snapshot.put("readings", metrics);
                editor.putString("last_ride", snapshot.toString());
            } catch (JSONException invalidReading) {
                Log.w(DeepStandby.TAG, "Letture OBD finali non salvate", invalidReading);
            }
        }
        persist(editor, flush);
    }

    private static final class Reading {
        final Double value;
        final String source;
        final long time;
        final long diagnosticStamp;

        Reading(Double value, String source, long time) { this(value, source, time, -1); }

        Reading(Double value, String source, long time, long diagnosticStamp) {
            this.diagnosticStamp = diagnosticStamp;
            this.value = value;
            this.source = source;
            this.time = time;
        }
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        return view;
    }

    private Button action(String label, int background, int foreground, Runnable click) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextColor(foreground);
        button.setTextSize(14);
        button.setPadding(dp(14), 0, dp(14), 0);
        button.setBackground(actionBackground(background));
        button.setOnClickListener(view -> click.run());
        return button;
    }

    private ImageButton iconAction(int icon, String label, int background, int foreground, Runnable click) {
        return iconAction(new ImageButton(this), icon, label, background, foreground, click);
    }

    private ImageButton iconAction(ImageButton button, int icon, String label, int background, int foreground, Runnable click) {
        button.setImageResource(icon);
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        button.setColorFilter(foreground);
        button.setContentDescription(label);
        button.setTooltipText(label);
        button.setBackground(actionBackground(background));
        button.setOnClickListener(view -> click.run());
        return button;
    }

    private android.graphics.drawable.RippleDrawable actionBackground(int color) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(7));
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x3fffffff), background, null);
    }

    private int dp(float count) {
        return Math.round(getResources().getDisplayMetrics().density * count);
    }

}
