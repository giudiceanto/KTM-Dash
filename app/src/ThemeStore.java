package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import android.os.Bundle;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class ThemeStore {
    private static final String PREFS = "dash_themes", IMPORTS = "imports", SELECTED = "selected";
    private static final String CLASSIC = "classic", RELIEF = "relief", RETRO = "retro7";
    private static final int REQUEST_IMPORT_THEME = 6830, REQUEST_EXPORT_THEME = 6831, MAX_THEMES = 11;
    private static final String PENDING_EXPORT = "dash_pending_theme_export";
    private static final String NIGHT_COLORS = "nightColors";
    private static final java.util.Map<Activity, String> exports = new java.util.IdentityHashMap<>();

    static void saveExport(Activity activity, Bundle state) {
        String pending = exports.get(activity);
        if (pending != null) state.putString(PENDING_EXPORT, pending);
    }

    static void restoreExport(Activity activity, Bundle state) {
        if (state == null) return;
        String pending = state.getString(PENDING_EXPORT);
        if (pending != null) exports.put(activity, pending);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static final class Entry {
        final JSONObject json;
        final ThemeProfile profile;
        Entry(JSONObject json) throws JSONException {
            this.json = json;
            profile = ThemeProfile.parse(json);
        }
        String id() { return "custom:" + profile.name; }
    }

    private static List<Entry> read(Context context) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray imports = new JSONArray(prefs(context).getString(IMPORTS, "[]"));
            String selected = prefs(context).getString(SELECTED, CLASSIC);
            for (int i = 0; i < imports.length() && i < MAX_THEMES; i++) {
                try {
                    Entry entry = new Entry(imports.getJSONObject(i));
                    if (reserved(entry.profile.name)) continue;
                    int duplicate = -1;
                    for (int j = 0; j < out.size(); j++)
                        if (out.get(j).profile.name.equalsIgnoreCase(entry.profile.name)) { duplicate = j; break; }
                    if (duplicate < 0) out.add(entry);
                    else if (entry.id().equals(selected)) out.set(duplicate, entry);
                } catch (JSONException ignored) { /* old or malformed imported entry */ }
            }
        } catch (JSONException ignored) { /* keep built-in themes available */ }
        return out;
    }

    // Owned by Activity lifecycle; only one controller per activity.
    private static final java.util.Map<Activity, DayNightTheme> controllers = new java.util.IdentityHashMap<>();

    private static DayNightTheme controller(Activity activity) {
        return controllers.computeIfAbsent(activity, a -> new DayNightTheme(a, prefs(a)));
    }

    static void start(Activity activity) { controller(activity).start(); }
    static void stop(Activity activity) {
        DayNightTheme control = controllers.get(activity);
        if (control != null) control.stop();
    }
    static void detach(Activity activity) {
        exports.remove(activity);
        DayNightTheme control = controllers.remove(activity);
        if (control != null) control.stop();
    }

    static void load(Activity activity, DashboardView view) {
        migrateBuiltInPalettes(activity);
        String id = prefs(activity).getString(SELECTED, CLASSIC);
        ThemeProfile base = active(activity);
        if (base == ThemeProfile.CLASSIC) id = CLASSIC;
        controller(activity).bind(view, id, base);
    }

    private static void migrateBuiltInPalettes(Context context) {
        SharedPreferences store = prefs(context);
        DayNightTheme.Settings settings = DayNightTheme.read(store);
        List<Entry> saved = null;
        String selected = store.getString(SELECTED, CLASSIC);
        String[] ids = {CLASSIC, RELIEF, RETRO};
        ThemeProfile[] builtIns = {ThemeProfile.CLASSIC, ThemeProfile.RELIEF, ThemeProfile.RETRO7};
        try {
            for (int i = 0; i < ids.length; i++) {
                String id = ids[i];
                JSONObject day = settings.dayPalettes.optJSONObject(id);
                JSONObject night = settings.nightPalettes.optJSONObject(id);
                if (day == null && night == null) continue;
                if (saved == null) saved = read(context);
                if (saved.size() >= MAX_THEMES) continue;
                ThemeProfile base = builtIns[i];
                String stem = base.name + " personalizzato", name = stem;
                for (int suffix = 2; nameExists(saved, name); suffix++) name = stem + " " + suffix;
                Entry copy = new Entry(base.asJson(name, DayNightTheme.defaultPalette(base, false)));
                saved.add(copy);
                settings.dayPalettes.put(copy.id(), day != null ? day
                        : DayNightTheme.encodePalette(DayNightTheme.defaultPalette(base, false)));
                settings.nightPalettes.put(copy.id(), night != null ? night
                        : DayNightTheme.encodePalette(DayNightTheme.defaultPalette(base, true)));
                settings.dayPalettes.remove(id);
                settings.nightPalettes.remove(id);
                if (id.equals(selected)) selected = copy.id();
            }
            if (saved != null) store.edit().putString(IMPORTS, pack(saved).toString())
                    .putString(SELECTED, selected)
                    .putString(DayNightTheme.KEY, settings.encode().toString()).apply();
        } catch (JSONException ignored) { /* Leave the prior palettes intact if migration cannot finish. */ }
    }

    private static boolean nameExists(List<Entry> saved, String name) {
        for (Entry entry : saved) if (entry.profile.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    private static ThemeProfile active(Context context) {
        String id = prefs(context).getString(SELECTED, CLASSIC);
        if (RELIEF.equals(id)) return ThemeProfile.RELIEF;
        if (RETRO.equals(id)) return ThemeProfile.RETRO7;
        for (Entry entry : read(context)) if (entry.id().equals(id)) return entry.profile;
        return ThemeProfile.CLASSIC;
    }

    static android.view.View quickDayNight(Activity activity) {
        DayNightTheme theme = controller(activity);
        DashPanels panels = new DashPanels(activity);
        android.widget.LinearLayout column = panels.stack(), choices = panels.row();
        choices.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LTR);
        android.widget.TextView day = panels.button("Giorno", false, () -> {});
        android.widget.TextView night = panels.button("Notte", false, () -> {});
        android.widget.TextView auto = panels.text("Automatico", 10, DashPanels.MUTED, false);
        auto.setGravity(android.view.Gravity.CENTER);
        choices.addView(day); choices.addView(night);
        column.addView(choices); column.addView(auto);
        Runnable refresh = () -> {
            styleQuickMode(panels, day, theme.manualSelected(false));
            styleQuickMode(panels, night, theme.manualSelected(true));
            auto.setVisibility(day.isSelected() || night.isSelected()
                    ? android.view.View.GONE : android.view.View.VISIBLE);
        };
        day.setOnClickListener(v -> { theme.selectManual(false); refresh.run(); });
        night.setOnClickListener(v -> { theme.selectManual(true); refresh.run(); });
        refresh.run();
        return column;
    }

    private static void styleQuickMode(DashPanels panels, android.widget.TextView button, boolean selected) {
        button.setSelected(selected);
        button.setTextColor(selected ? DashPanels.ORANGE : DashPanels.WHITE);
        button.setBackground(panels.shape(selected ? 0xff30251e : 0xff262a31,
                selected ? DashPanels.ORANGE : DashPanels.DIVIDER, 7));
    }

    static void show(Activity activity, DashboardView view) {
        List<Entry> saved = read(activity);
        List<String> options = new ArrayList<>();
        options.add("Classico"); options.add("Rilievo 3D"); options.add("Retro 7");
        String current = prefs(activity).getString(SELECTED, CLASSIC);
        int selected = RELIEF.equals(current) ? 1 : (RETRO.equals(current) ? 2 : 0);
        for (Entry e : saved) {
            if (e.id().equals(current)) selected = options.size();
            options.add(e.profile.name + " (personale)");
        }
        DashPanels panels = new DashPanels(activity);
        android.widget.LinearLayout heading = panels.row();
        heading.setPadding(panels.dp(20),panels.dp(8),panels.dp(16),panels.dp(5));
        heading.addView(panels.text("Tema cruscotto", 19, DashPanels.WHITE, true),
                new android.widget.LinearLayout.LayoutParams(0,-2,1));
        heading.addView(quickDayNight(activity));
        new AlertDialog.Builder(activity).setCustomTitle(heading)
                .setSingleChoiceItems(options.toArray(new String[0]), selected, (picker, index) -> {
                    String id = index == 0 ? CLASSIC : index == 1 ? RELIEF : index == 2 ? RETRO : saved.get(index - 3).id();
                    prefs(activity).edit().putString(SELECTED, id).apply();
                    load(activity, view);
                    if (index != 0 && !view.supportsReliefTheme())
                        notify(activity, "Il tema si applica al cruscotto in orizzontale.");
                })
                .setNeutralButton("Gestisci temi", (picker, which) -> manage(activity, view))
                .setPositiveButton("Chiudi", null).show();
    }

    private static void manage(Activity activity, DashboardView view) {
        new AlertDialog.Builder(activity).setTitle("Gestisci temi")
                .setItems(new String[] {"Impostazioni giorno/notte", "Importa tema", "Esporta tema", "Salva tema con nome", "Dimensione caratteri", "Elimina tema salvato"}, (d, choice) -> {
                    if (choice == 0) controller(activity).show((day, night, done) ->
                            saveNamedCopy(activity, view, active(activity), day, night, done, null),
                            () -> manage(activity, view));
                    else if (choice == 1) open(activity);
                    else if (choice == 2) chooseToExport(activity, view);
                    else if (choice == 3) saveCurrentPalette(activity, view);
                    else if (choice == 4) editTypeSizes(activity, view);
                    else chooseToDelete(activity, view);
                })
                .setNegativeButton("Indietro", (d, w) -> show(activity, view)).show();
    }

    private static void editTypeSizes(Activity activity, DashboardView view) {
        ThemeProfile base = active(activity);
        DayNightTheme control = controller(activity);
        Runnable back = () -> manage(activity, view);
        int[] day = control.currentPalette(false), night = control.currentPalette(true);
        ThemeSizeEditor.show(activity, base, day, night, control.currentNight(), (sizes, done) -> {
            ThemeProfile changed = base.withTypeSizes(sizes);
            if (base.builtIn()) {
                saveNamedCopy(activity, view, changed, day, night, () -> { done.run(); back.run(); }, null);
                return;
            }
            try {
                List<Entry> saved = read(activity);
                for (int i = 0; i < saved.size(); i++) {
                    Entry old = saved.get(i);
                    if (!old.profile.name.equals(base.name)) continue;
                    saved.set(i, new Entry(changed.asJson(base.name, base.palette())));
                    persist(activity, view, saved, old.id());
                    done.run();
                    back.run();
                    return;
                }
            } catch (JSONException ignored) { }
            notify(activity, "Impossibile salvare le dimensioni.");
        }, back);
    }

    private static void saveCurrentPalette(Activity activity, DashboardView view) {
        DayNightTheme control = controller(activity);
        saveNamedCopy(activity, view, active(activity), control.currentPalette(false),
                control.currentPalette(true), () -> show(activity, view), () -> manage(activity, view));
    }

    private static void saveNamedCopy(Activity activity, DashboardView view, ThemeProfile base,
                                      int[] day, int[] night, Runnable done, Runnable back) {
        DashPanels panels = new DashPanels(activity);
        android.widget.LinearLayout box = panels.stack();
        box.setPadding(panels.dp(24), panels.dp(4), panels.dp(24), panels.dp(8));
        android.widget.EditText name = new InlineEditText(activity);
        name.setSingleLine(true);
        name.setHint("Nome del nuovo tema");
        name.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(32) });
        box.addView(name);
        AlertDialog form = new AlertDialog.Builder(activity).setTitle("Salva tema con nome")
                .setView(box).setNegativeButton("Annulla", (d, w) -> { if (back != null) back.run(); })
                .setPositiveButton("Salva", null).create();
        if (back != null) form.setOnCancelListener(d -> back.run());
        form.setOnShowListener(d -> form.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String entered = name.getText().toString().trim();
            if (entered.isEmpty()) { name.setError("Inserisci un nome."); return; }
            try {
                Entry copy = new Entry(base.asJson(entered, day));
                String problem = saveEntry(activity, view, copy, "Tema salvato", () -> {
                    form.dismiss();
                    done.run();
                }, new JSONObject[] {DayNightTheme.encodePalette(day), DayNightTheme.encodePalette(night)});
                if (problem != null) name.setError(problem);
            } catch (JSONException invalid) { name.setError(invalid.getMessage()); }
        }));
        InlineEditText.showDialog(form);
    }

    private static void chooseToDelete(Activity activity, DashboardView view) {
        List<Entry> saved = read(activity);
        if (saved.isEmpty()) {
            notify(activity, "Non ci sono temi personali da eliminare.");
            show(activity, view);
            return;
        }
        String[] names = new String[saved.size()];
        for (int i = 0; i < saved.size(); i++) names[i] = saved.get(i).profile.name;
        new AlertDialog.Builder(activity).setTitle("Elimina tema salvato")
                .setItems(names, (d, which) -> {
                    Entry entry = saved.get(which);
                    new AlertDialog.Builder(activity).setTitle("Eliminare il tema?")
                            .setMessage("Il tema «" + entry.profile.name + "» verr\u00e0 eliminato.")
                            .setNegativeButton("Annulla", (q, w) -> chooseToDelete(activity, view))
                            .setPositiveButton("Elimina", (q, w) -> {
                                List<Entry> updated = read(activity);
                                updated.removeIf(e -> e.id().equals(entry.id()));
                                String selected = prefs(activity).getString(SELECTED, CLASSIC);
                                SharedPreferences pref = prefs(activity);
                                SharedPreferences.Editor change = pref.edit();
                                DayNightTheme.dropPalettes(pref, change, entry.id());
                                change.apply();
                                persist(activity, view, updated, entry.id().equals(selected) ? CLASSIC : selected);
                                show(activity, view);
                            }).show();
                })
                .setNegativeButton("Indietro", (d, w) -> manage(activity, view)).show();
    }

    private static void chooseToExport(Activity activity, DashboardView view) {
        List<Entry> saved = read(activity);
        if (saved.isEmpty()) {
            new AlertDialog.Builder(activity).setTitle("Esporta tema")
                    .setMessage("Non ci sono temi personali. Usa «Salva tema con nome» per crearne uno.")
                    .setPositiveButton("OK", (d, w) -> manage(activity, view)).show();
            return;
        }
        String[] names = saved.stream().map(entry -> entry.profile.name).toArray(String[]::new);
        new AlertDialog.Builder(activity).setTitle("Esporta tema")
                .setItems(names, (d, index) -> requestExport(activity, view, saved.get(index)))
                .setNegativeButton("Indietro", (d, w) -> manage(activity, view))
                .setOnCancelListener(d -> manage(activity, view)).show();
    }

    private static void requestExport(Activity activity, DashboardView view, Entry entry) {
        try {
            DayNightTheme.Settings settings = DayNightTheme.read(prefs(activity));
            int[] day = DayNightTheme.palette(settings, entry.id(), entry.profile, false);
            int[] night = DayNightTheme.palette(settings, entry.id(), entry.profile, true);
            JSONObject json = entry.profile.asJson(entry.profile.name, day);
            json.put(NIGHT_COLORS, DayNightTheme.encodePalette(night));
            exports.put(activity, json.toString(2));
            Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json");
            String name = entry.profile.name.replaceAll("[^\\p{L}\\p{N} _.-]", "_");
            picker.putExtra(Intent.EXTRA_TITLE, "DashOS - " + name + ".json");
            activity.startActivityForResult(picker, REQUEST_EXPORT_THEME);
        } catch (JSONException | android.content.ActivityNotFoundException e) {
            exports.remove(activity);
            notify(activity, "Impossibile preparare il file del tema.");
            manage(activity, view);
        }
    }

    private static void finishExport(Activity activity, DashboardView view, int result, Intent data) {
        String pending = exports.remove(activity);
        if (result != Activity.RESULT_OK) { manage(activity, view); return; }
        Uri uri = data == null ? null : data.getData();
        if (pending == null || uri == null || !"content".equals(uri.getScheme())) {
            notify(activity, "Impossibile salvare il file del tema.");
            manage(activity, view);
            return;
        }
        new Thread(() -> {
            boolean written = false;
            try {
                try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("missing");
                    out.write(pending.getBytes(StandardCharsets.UTF_8));
                }
                written = true;
            } catch (IOException | SecurityException ignored) {}
            final boolean ok = written;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                notify(activity, ok ? "Tema esportato" : "Impossibile salvare il file del tema.");
                manage(activity, view);
            });
        }, "DashThemeExport").start();
    }

    private static void open(Activity activity) {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        // File providers sometimes advertise JSON as text/plain or application/octet-stream.
        picker.setType("*/*");
        try { activity.startActivityForResult(picker, REQUEST_IMPORT_THEME); }
        catch (android.content.ActivityNotFoundException e) {
            notify(activity, "Nessun gestore documenti disponibile.");
        }
    }

    static boolean onActivityResult(Activity activity, DashboardView view, int request, int result, Intent data) {
        if (request == REQUEST_EXPORT_THEME) { finishExport(activity, view, result, data); return true; }
        if (request != REQUEST_IMPORT_THEME) return false;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) {
            show(activity, view);
            return true;
        }
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) {
            notify(activity, "Seleziona un file JSON dal gestore documenti.");
            return true;
        }
        new Thread(() -> {
            try {
                JSONObject json = ThemeProfile.decode(readBounded(activity, uri));
                JSONObject night = json.has(NIGHT_COLORS)
                        ? DayNightTheme.encodePalette(DayNightTheme.decodePalette(json.getJSONObject(NIGHT_COLORS))) : null;
                json.remove(NIGHT_COLORS);
                Entry entry = new Entry(json);
                JSONObject[] palettes = night == null ? null
                        : new JSONObject[] {DayNightTheme.encodePalette(entry.profile.palette()), night};
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) store(activity, view, entry, palettes);
                });
            } catch (IOException | JSONException | SecurityException e) {
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed())
                        new AlertDialog.Builder(activity).setTitle("Tema non importato")
                                .setMessage(e instanceof JSONException ? "File JSON non valido o incompatibile. "
                                        + "Controlla il formato del tema." : "Non riesco a leggere il file JSON (massimo 8 KB).")
                                .setPositiveButton("OK", null).show();
                });
            }
        }, "DashThemeImport").start();
        return true;
    }

    private static String readBounded(Context context, Uri uri) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IOException("missing");
            byte[] chunk = new byte[1024];
            for (int n; (n = in.read(chunk)) != -1;) {
                if (out.size() + n > ThemeProfile.MAX_BYTES) throw new IOException("too large");
                out.write(chunk, 0, n);
            }
            byte[] bytes = out.toByteArray();
            int bom = bytes.length >= 3 && (bytes[0] & 255) == 239 && (bytes[1] & 255) == 187
                    && (bytes[2] & 255) == 191 ? 3 : 0;
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, bom, bytes.length - bom)).toString();
        }
    }

    private static String saveEdited(Activity activity, DashboardView view, ThemeProfile base,
                                     String name, int[] palette, Runnable done) {
        try {
            Entry entry = new Entry(base.asJson(name.trim(), palette));
            return saveEntry(activity, view, entry, "Tema salvato", done);
        } catch (JSONException invalid) { return invalid.getMessage(); }
    }

    private static boolean reserved(String name) {
        return name.equalsIgnoreCase(ThemeProfile.CLASSIC.name)
                || name.equalsIgnoreCase(ThemeProfile.RELIEF.name)
                || name.equalsIgnoreCase(ThemeProfile.RETRO7.name);
    }

    private static void store(Activity activity, DashboardView view, Entry entry, JSONObject[] palettes) {
        String error = saveEntry(activity, view, entry, "Tema importato", () -> show(activity, view), palettes);
        if (error != null) { notify(activity, error); show(activity, view); }
    }

    private static String saveEntry(Activity activity, DashboardView view, Entry entry,
                                    String success, Runnable done) {
        return saveEntry(activity, view, entry, success, done, null);
    }

    private static String saveEntry(Activity activity, DashboardView view, Entry entry,
                                    String success, Runnable done, JSONObject[] pair) {
        if (reserved(entry.profile.name)) return "Scegli un nome diverso dai temi integrati.";
        List<Entry> saved = read(activity);
        for (int i = 0; i < saved.size(); i++) {
            Entry other = saved.get(i);
            if (!other.profile.name.equalsIgnoreCase(entry.profile.name)) continue;
            final int replace = i;
            new AlertDialog.Builder(activity).setTitle("Sovrascrivere il tema?")
                    .setMessage("Esiste gi\u00e0 «" + other.profile.name + "». Vuoi sostituirlo?")
                    .setNegativeButton("Annulla", (d, w) -> {
                        if ("Tema importato".equals(success)) show(activity, view);
                    })
                    .setPositiveButton("Sovrascrivi", (d, w) -> {
                        saved.set(replace, entry);
                        if (!persistCopy(activity, view, saved, entry.id(), other.id(), pair)) {
                            notify(activity, "Impossibile salvare il tema.");
                            return;
                        }
                        notify(activity, success + ": " + entry.profile.name);
                        done.run();
                    }).show();
            return null;
        }
        if (saved.size() >= MAX_THEMES) return "Hai raggiunto il limite di " + MAX_THEMES + " temi personali.";
        saved.add(entry);
        if (!persistCopy(activity, view, saved, entry.id(), null, pair)) return "Impossibile salvare il tema.";
        notify(activity, success + ": " + entry.profile.name);
        done.run();
        return null;
    }

    private static boolean persistCopy(Activity activity, DashboardView view, List<Entry> saved,
                                       String id, String previousId, JSONObject[] pair) {
        SharedPreferences store = prefs(activity);
        SharedPreferences.Editor edit = store.edit().putString(IMPORTS, pack(saved).toString())
                .putString(SELECTED, id);
        try {
            if (pair != null || previousId != null && !previousId.equals(id)) {
                DayNightTheme.Settings settings = DayNightTheme.read(store);
                if (previousId != null) {
                    settings.dayPalettes.remove(previousId);
                    settings.nightPalettes.remove(previousId);
                }
                if (pair != null) {
                    settings.dayPalettes.put(id, pair[0]);
                    settings.nightPalettes.put(id, pair[1]);
                }
                edit.putString(DayNightTheme.KEY, settings.encode().toString());
            }
        } catch (JSONException invalid) { return false; }
        edit.apply();
        load(activity, view);
        return true;
    }

    private static JSONArray pack(List<Entry> saved) {
        JSONArray array = new JSONArray();
        for (Entry e : saved) array.put(e.json);
        return array;
    }

    private static void persist(Activity activity, DashboardView view, List<Entry> saved, String selected) {
        prefs(activity).edit().putString(IMPORTS, pack(saved).toString()).putString(SELECTED, selected).apply();
        load(activity, view);
    }

    static final class Snapshot {
        private final String selected;
        private final JSONArray imports;
        private final JSONObject dayNight;

        private Snapshot(String selected, JSONArray imports, JSONObject dayNight) {
            this.selected = selected;
            this.imports = imports;
            this.dayNight = dayNight;
        }

        JSONObject encode() throws JSONException {
            JSONObject out = new JSONObject().put(SELECTED, selected).put(IMPORTS, imports);
            if (dayNight != null) out.put(DayNightTheme.KEY, dayNight);
            return out;
        }

        static Snapshot decode(JSONObject json) throws JSONException {
            Object value = json.get(SELECTED);
            if (!(value instanceof String)) throw new JSONException("Invalid selected theme");
            String selected = (String) value;
            boolean found = CLASSIC.equals(selected) || RELIEF.equals(selected) || RETRO.equals(selected);
            JSONArray raw = json.getJSONArray(IMPORTS), safe = new JSONArray();
            if (raw.length() > MAX_THEMES) throw new JSONException("Too many themes");
            List<String> names = new ArrayList<>();
            for (int i = 0; i < raw.length(); i++) {
                Entry e = new Entry(raw.getJSONObject(i));
                if (reserved(e.profile.name)) throw new JSONException("Reserved theme");
                for (String name : names) if (name.equalsIgnoreCase(e.profile.name))
                    throw new JSONException("Duplicate theme");
                names.add(e.profile.name);
                safe.put(e.profile.asJson(e.profile.name, e.profile.palette()));
                if (e.id().equals(selected)) found = true;
            }
            if (!found) throw new JSONException("Unknown selected theme");
            return new Snapshot(selected, safe, json.has(DayNightTheme.KEY)
                    ? DayNightTheme.sanitize(json.getJSONObject(DayNightTheme.KEY)) : null);
        }
    }

    static Snapshot snapshot(Context context) {
        List<Entry> saved = read(context);
        String selected = prefs(context).getString(SELECTED, CLASSIC);
        if (!CLASSIC.equals(selected) && !RELIEF.equals(selected) && !RETRO.equals(selected)) {
            boolean found = false;
            for (Entry entry : saved) if (entry.id().equals(selected)) found = true;
            if (!found) selected = CLASSIC;
        }
        JSONObject paletteSettings = null;
        try { paletteSettings = DayNightTheme.snapshot(prefs(context)); } catch (JSONException ignored) {}
        return new Snapshot(selected, pack(saved), paletteSettings);
    }

    static boolean restore(Context context, Snapshot snapshot) {
        SharedPreferences.Editor edit = prefs(context).edit().putString(IMPORTS, snapshot.imports.toString())
                .putString(SELECTED, snapshot.selected);
        if (snapshot.dayNight == null) edit.remove(DayNightTheme.KEY);
        else edit.putString(DayNightTheme.KEY, snapshot.dayNight.toString());
        return edit.commit();
    }

    private static void notify(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
    }
}
