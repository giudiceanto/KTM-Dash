package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;
import java.time.ZonedDateTime;
import java.util.Iterator;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/** Applies a palette to the active layout only; does not change screen brightness or touch OBD. */
final class DayNightTheme implements SensorEventListener {
    static final String KEY = "dayNight";
    private static final String[] MODES = {"Giorno", "Notte", "Orari personalizzati", "Sensore di luce"};
    private static final int DAY = 0, NIGHT = 1, SCHEDULE = 2, LEGACY_SOLAR = 3, SENSOR = 4;
    private static final int[] MODE_IDS = {DAY, NIGHT, SCHEDULE, SENSOR};
    private static int modeIndex(int mode) { return mode == SENSOR ? 3 : mode; }
    private static final String DAY_COLORS = "dayPalettes", NIGHT_COLORS = "nightPalettes";

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SensorManager sensors;
    private final Sensor lightSensor;
    private final DayNightRules.Light light = new DayNightRules.Light();
    private final Runnable tick = this::runTick;
    private boolean running, listening;
    private DashboardView view;
    private String id;
    private ThemeProfile base;
    private Settings settings;
    private Boolean appliedNight;

    DayNightTheme(Activity activity, SharedPreferences prefs) {
        this.activity = activity;
        this.prefs = prefs;
        sensors = activity.getSystemService(SensorManager.class);
        lightSensor = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        settings = read(prefs);
    }

    static final class Settings {
        int mode, lastAutomatic = -1, day = 420, night = 1200;
        boolean tunnel;
        JSONObject dayPalettes = new JSONObject(), nightPalettes = new JSONObject();

        static Settings parse(JSONObject o) throws JSONException {
            Settings s = new Settings();
            s.mode = o.getInt("mode");
            if (s.mode == LEGACY_SOLAR) s.mode = SCHEDULE;
            int last = o.optInt("lastAutomatic", -1);
            if (last == LEGACY_SOLAR) last = SCHEDULE;
            s.lastAutomatic = s.mode >= SCHEDULE ? s.mode
                    : last >= SCHEDULE && last <= SENSOR ? last : -1;
            s.tunnel = o.optBoolean("tunnel", false);
            s.day = o.getInt("day");
            s.night = o.getInt("night");
            if (s.mode < DAY || s.mode > SENSOR || s.day < 0 || s.day > 1439 || s.night < 0
                    || s.night > 1439 || s.day == s.night) throw new JSONException("Orari o modalit\u00e0 non validi.");
            s.dayPalettes = parsePalettes(o.optJSONObject(DAY_COLORS));
            s.nightPalettes = parsePalettes(o.optJSONObject(NIGHT_COLORS));
            return s;
        }

        JSONObject encode() throws JSONException {
            JSONObject out = new JSONObject().put("mode", mode)
                    .put("lastAutomatic", mode >= SCHEDULE ? mode : lastAutomatic)
                    .put("day", day).put("night", night)
                    .put("tunnel", tunnel).put(DAY_COLORS, dayPalettes).put(NIGHT_COLORS, nightPalettes);
            return out;
        }
    }

    private static JSONObject parsePalettes(JSONObject all) throws JSONException {
        JSONObject out = new JSONObject();
        if (all == null) return out;
        if (all.length() > 11) throw new JSONException("Troppe palette.");
        for (Iterator<String> it = all.keys(); it.hasNext();) {
            String id = it.next();
            if (!(id.equals("classic") || id.equals("relief") || id.equals("retro7")
                    || id.startsWith("custom:") && id.length() > 7 && id.length() <= 39)) {
                throw new JSONException("Identificativo palette non valido.");
            }
            out.put(id, encodePalette(decodePalette(all.getJSONObject(id))));
        }
        return out;
    }

    static JSONObject encodePalette(int[] palette) throws JSONException {
        JSONObject o = new JSONObject();
        for (int i = 0; i < ThemeProfile.PALETTE_KEYS.length; i++)
            if (i != ThemeProfile.RPM_TIP_COLOR || palette[i] != 0)
                o.put(ThemeProfile.PALETTE_KEYS[i], ThemeProfile.hex(palette[i]));
        return o;
    }

    static int[] decodePalette(JSONObject o) throws JSONException {
        int[] p = new int[ThemeProfile.PALETTE_KEYS.length];
        int count = 0;
        for (int i = 0; i < p.length; i++) {
            String key = ThemeProfile.PALETTE_KEYS[i];
            if (i == ThemeProfile.RPM_TIP_COLOR && !o.has(key)) continue;
            if (i == 7 && !o.has(key)) {
                p[i] = ThemeProfile.defaultReadoutColor(p[0]);
                continue;
            }
            count++;
            String text = o.getString(key);
            if (!text.matches("#[0-9a-fA-F]{6}")) throw new JSONException("Colore non valido.");
            p[i] = Color.parseColor(text);
        }
        if (o.length() != count) throw new JSONException("Chiave palette non valida.");
        return p;
    }

    static Settings read(SharedPreferences prefs) {
        try {
            String text = prefs.getString(KEY, "");
            return text.isEmpty() ? new Settings() : Settings.parse(new JSONObject(text));
        } catch (JSONException | ClassCastException bad) { return new Settings(); }
    }

    static JSONObject snapshot(SharedPreferences prefs) throws JSONException { return read(prefs).encode(); }
    static JSONObject sanitize(JSONObject object) throws JSONException { return Settings.parse(object).encode(); }

    void bind(DashboardView view, String id, ThemeProfile base) {
        if (this.view != null && this.view != view) this.view.finishPaletteTransition(true);
        this.view = view;
        this.id = id;
        this.base = base;
        reload();
    }

    void reload() {
        int oldMode = settings.mode;
        boolean oldTunnel = settings.tunnel;
        settings = read(prefs);
        if (oldMode != settings.mode || oldTunnel != settings.tunnel) light.reset();
        appliedNight = null;
        refreshSensor();
        runTick();
    }

    void start() { running = true; refreshSensor(); runTick(); }

    void stop() {
        running = false;
        handler.removeCallbacks(tick);
        refreshSensor();
        light.reset();
        if (view != null) view.finishPaletteTransition(true);
    }

    private void refreshSensor() {
        boolean desired = running && lightSensor != null && (settings.mode == SENSOR
                || settings.tunnel && settings.mode == SCHEDULE);
        if (desired && !listening) listening = sensors.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
        else if (!desired && listening) {
            sensors.unregisterListener(this);
            listening = false;
        }
    }

    private void runTick() {
        handler.removeCallbacks(tick);
        if (view != null) {
            boolean night = isNight();
            if (appliedNight == null || night != appliedNight) {
                appliedNight = night;
                ThemeProfile next = base.preview(palette(settings, id, base, night));
                view.transitionTheme(next, night, running && view.isShown());
            }
        }
        if (running && settings.mode >= SCHEDULE)
            handler.postDelayed(tick, listening ? 550 : 5000);
    }

    private boolean isNight() {
        if (settings.mode == DAY || settings.mode == NIGHT) return settings.mode == NIGHT;
        ZonedDateTime time = ZonedDateTime.now();
        boolean fallback = DayNightRules.scheduleNight(time.getHour()*60 + time.getMinute(), settings.day, settings.night);
        long now = SystemClock.elapsedRealtime();
        if (settings.mode == SENSOR && listening) return light.evaluate(now, fallback);
        if (settings.tunnel && listening) {
            boolean tunnelNight = light.evaluate(now, false);
            return DayNightRules.withTunnel(fallback, tunnelNight);
        }
        return fallback;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (listening && event.values.length > 0) light.sample(event.values[0]);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    static int[] defaultPalette(ThemeProfile base, boolean night) {
        int[] p = night ? base.palette() : base.defaultDayPalette();
        if (night) {
            p[0] = 0xff0a0c10; p[1] = 0xff141820; p[2] = 0xff0e1117; p[5] = 0xff252b35;
            p[3] = 0xffdc935f; p[4] = 0xffe6ab83; p[6] = 0xffcfbba6;
        }
        if (night) p[ThemeProfile.RPM_TIP_COLOR] = 0xffffffff;
        else if (p[ThemeProfile.RPM_TIP_COLOR] == 0) p[ThemeProfile.RPM_TIP_COLOR] = 0xff000000;
        return p;
    }

    static int[] palette(Settings s, String id, ThemeProfile base, boolean night) {
        JSONObject raw = base.builtIn() ? null : (night ? s.nightPalettes : s.dayPalettes).optJSONObject(id);
        if (raw != null) try {
            int[] p = decodePalette(raw);
            if (p[ThemeProfile.RPM_TIP_COLOR] == 0) p[ThemeProfile.RPM_TIP_COLOR] = night ? 0xffffffff : 0xff000000;
            return p;
        } catch (JSONException ignored) {}
        return defaultPalette(base, night);
    }

    static void dropPalettes(SharedPreferences prefs, SharedPreferences.Editor transaction, String id) {
        Settings s = read(prefs);
        s.dayPalettes.remove(id);
        s.nightPalettes.remove(id);
        try { transaction.putString(KEY, s.encode().toString()); } catch (JSONException ignored) {}
    }

    boolean currentNight() { return isNight(); }

    int[] currentPalette(boolean night) { return palette(settings, id, base, night); }

    boolean manualSelected(boolean night) { return settings.mode == (night ? NIGHT : DAY); }

    void selectManual(boolean night) {
        Settings draft = read(prefs);
        int mode = night ? NIGHT : DAY;
        if (draft.mode == mode) {
            int auto = draft.lastAutomatic;
            if (auto == -1) auto = lightSensor == null ? SCHEDULE : SENSOR;
            if (auto == SENSOR && lightSensor == null)
                auto = SCHEDULE;
            draft.mode = auto;
        } else {
            if (draft.mode >= SCHEDULE) draft.lastAutomatic = draft.mode;
            draft.mode = mode;
        }
        saveSafely(draft);
    }

    void show(CopyTheme copy, Runnable back) {
        if (base == null) return;
        String suffix = Boolean.TRUE.equals(appliedNight) ? "Notte" : "Giorno";
        new AlertDialog.Builder(activity).setTitle("Impostazioni giorno/notte")
                .setItems(new String[] {"Commutazione: " + MODES[modeIndex(settings.mode)] + " (ora: " + suffix + ")",
                        "Modifica colori Giorno", "Modifica colori Notte"}, (d, item) -> {
                    if (item == 0) chooseMode(copy, back);
                    else editPalette(item == 2, copy, back);
                })
                .setNegativeButton("Indietro", (d, w) -> back.run()).show();
    }

    interface CopyTheme { void save(int[] day, int[] night, Runnable done); }

    private void editPalette(boolean night, CopyTheme copy, Runnable back) {
        String themeId = id;
        ThemeColorEditor.showVariant(activity, base, palette(settings, id, base, night), defaultPalette(base, night),
                night ? "Colori Notte" : "Colori Giorno", (name, p, done) -> {
                    if (base.builtIn()) {
                        copy.save(night ? currentPalette(false) : p, night ? p : currentPalette(true), () -> {
                            done.run();
                            show(copy, back);
                        });
                        return null;
                    }
                    try {
                        Settings draft = read(prefs);
                        (night ? draft.nightPalettes : draft.dayPalettes).put(themeId, encodePalette(p));
                        save(draft);
                        done.run();
                        show(copy, back);
                        return null;
                    } catch (JSONException e) { return "Impossibile salvare la palette."; }
                }, () -> show(copy, back));
    }

    private void chooseMode(CopyTheme copy, Runnable back) {
        String[] labels = MODES.clone();
        if (lightSensor == null) labels[modeIndex(SENSOR)] += " (non disponibile su questo telefono)";
        new AlertDialog.Builder(activity).setTitle("Commutazione Giorno / Notte")
                .setSingleChoiceItems(labels, modeIndex(settings.mode), (dialog, index) -> {
                    int mode = MODE_IDS[index];
                    if (mode == SENSOR && lightSensor == null) {
                        Toast.makeText(activity, "Il telefono non espone un sensore di luce.", Toast.LENGTH_SHORT).show();
                        if (dialog instanceof AlertDialog)
                            ((AlertDialog)dialog).getListView().setItemChecked(modeIndex(settings.mode), true);
                        return;
                    }
                    dialog.dismiss();
                    Settings draft = read(prefs);
                    draft.mode = mode;
                    if (mode == SCHEDULE || mode == SENSOR) configure(draft, copy, back);
                    else { saveSafely(draft); show(copy, back); }
                })
                .setNegativeButton("Indietro", (d, w) -> show(copy, back)).show();
    }

    private void configure(Settings draft, CopyTheme copy, Runnable back) {
        DashPanels style = new DashPanels(activity);
        LinearLayout form = style.stack();
        form.setPadding(style.dp(20), style.dp(6), style.dp(20), style.dp(6));
        form.addView(style.text(draft.mode == SENSOR ? "Passa a Notte a 15 lux o meno. Per tornare a Giorno tiene conto della luce che c\u2019era prima del buio. "
                        + "Usa questi orari finch\u00e9 non arriva una lettura."
                : "Imposta gli orari locali di cambio palette.", 14, DashPanels.MUTED, false));
        EditText first = field("Inizio Giorno (HH:MM)", formatTime(draft.day));
        EditText second = field("Inizio Notte (HH:MM)", formatTime(draft.night));
        form.addView(style.text(first.getHint().toString(), 14, DashPanels.MUTED, true));
        form.addView(first);
        form.addView(style.text(second.getHint().toString(), 14, DashPanels.MUTED, true));
        form.addView(second);
        android.widget.CheckBox tunnel = new android.widget.CheckBox(activity);
        if (draft.mode == SCHEDULE) {
            tunnel.setText(lightSensor == null ? "Modalit\u00e0 galleria (sensore non disponibile)" : "Usa Notte in galleria");
            tunnel.setChecked(draft.tunnel);
            tunnel.setEnabled(lightSensor != null);
            form.addView(tunnel);
            form.addView(style.text("Al buio passa a Notte dopo pochi secondi, poi torna a Giorno quando la luce risale verso il livello precedente. "
                    + "Di notte il sensore non forza mai Giorno.", 13, DashPanels.MUTED, false));
        }
        ScrollView scroll = new ScrollView(activity); scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(MODES[modeIndex(draft.mode)]).setView(scroll)
                .setNegativeButton("Annulla", (d, w) -> chooseMode(copy, back))
                .setPositiveButton("Salva", null).create();
        dialog.setOnCancelListener(ignored -> chooseMode(copy, back));
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = first.getText().toString().trim(), b = second.getText().toString().trim();
            int day = parseTime(a), night = parseTime(b);
            if (day < 0 || night < 0 || day == night) {
                if (day < 0) first.setError("Usa HH:MM.");
                if (night < 0) second.setError("Usa HH:MM.");
                else if (day == night) second.setError("Scegli un orario diverso.");
                return;
            }
            draft.day = day; draft.night = night;
            if (draft.mode == SCHEDULE) draft.tunnel = tunnel.isChecked();
            if (saveSafely(draft)) { dialog.dismiss(); show(copy, back); }
        }));
        InlineEditText.showDialog(dialog);
    }

    private EditText field(String label, String value) {
        EditText field = new InlineEditText(activity);
        field.setHint(label);
        field.setContentDescription(label);
        field.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[] { new InputFilter.LengthFilter(5) });
        field.setText(value);
        return field;
    }

    private static String formatTime(int m) { return String.format(Locale.ROOT, "%02d:%02d", m/60, m%60); }
    private static int parseTime(String s) {
        if (!s.matches("[0-9]{1,2}:[0-9]{2}")) return -1;
        String[] parts = s.split(":");
        int h = Integer.parseInt(parts[0]), m = Integer.parseInt(parts[1]);
        return h < 24 && m < 60 ? 60*h + m : -1;
    }

    private void save(Settings draft) throws JSONException {
        prefs.edit().putString(KEY, draft.encode().toString()).apply();
        reload();
    }
    private boolean saveSafely(Settings draft) {
        try { save(draft); return true; }
        catch (JSONException e) {
            Toast.makeText(activity, "Impossibile salvare le impostazioni.", Toast.LENGTH_SHORT).show();
            return false;
        }
    }
}
