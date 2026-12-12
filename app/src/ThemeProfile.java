package it.antoniogiudice.ktm690dash;

import android.graphics.Color;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.Iterator;

final class ThemeProfile {
    static final int MAX_BYTES = 8192;
    static final ThemeProfile RELIEF = new ThemeProfile("Rilievo 3D", false, false);
    static final ThemeProfile RETRO7 = new ThemeProfile("Retro 7", true, false);
    static final ThemeProfile CLASSIC = new ThemeProfile("Classico", false, true);
    static final int SPEED_WHITE = 0xfff2f6f8;
    static final String[] PALETTE_KEYS = {"background", "panelTop", "panelBottom", "accent", "gear", "track", "speed", "readouts", "rpmTip"};
    static final int RPM_TIP_COLOR = 8;
    final String name;
    private final int[] typeSizes;
    int[] typeSizes() { return typeSizes.clone(); }
    float font(DashType section, float size) { return size * typeSizes[section.ordinal()] / 100f; }
    final int background, panelTop, panelBottom, accent, gear, track, speedColor, readoutColor, rpmTipColor;
    final boolean hook, retro, classic;
    final int speedX, rpmX, gearX, speedSize, gearSize, segments, lean;

    private ThemeProfile(String name, boolean retro, boolean classic) {
        this.name = name;
        typeSizes = DashType.defaults();
        this.retro = retro; this.classic = classic;
        background = classic ? 0xff13171b : 0xff111417;
        panelTop = classic ? 0xff1b2025 : 0xff292f35;
        panelBottom = classic ? 0xff1b2025 : 0xff171a1e;
        accent = classic ? 0xffff6600 : 0xffff8c43;
        gear = classic ? 0xffffb45f : 0xffffa361;
        track = classic ? 0xff343e47 : 0xff39434c;
        speedColor = SPEED_WHITE;
        readoutColor = SPEED_WHITE;
        rpmTipColor = 0;
        hook = !classic && !retro; speedX = 455; rpmX = 204; gearX = 779;
        speedSize = 141; gearSize = 94; segments = TachoScale.DEFAULT_SEGMENTS; lean = 12;
    }

    private ThemeProfile(JSONObject json) throws JSONException {
        keys(json, "schema", "name", "tachometer", "colors", "layout", "style", "typeSizes");
        JSONObject type = json.has("typeSizes") ? json.getJSONObject("typeSizes") : new JSONObject();
        DashType[] sections = DashType.values();
        keys(type, Arrays.stream(sections).map(section -> section.key).toArray(String[]::new));
        typeSizes = DashType.defaults();
        for (DashType section : sections) typeSizes[section.ordinal()] = number(type, section.key, DashType.DEFAULT, DashType.MIN, DashType.MAX);
        if (number(json, "schema", 0, 0, 100) != 1) throw new JSONException("Versione del tema non supportata.");
        name = exactString(json, "name").trim();
        if (name.length() < 1 || name.length() > 32 || name.matches("(?s).*[\\p{Cc}\\p{Cf}].*"))
            throw new JSONException("Nome non valido.");
        String style = json.has("style") ? exactString(json, "style") : "relief";
        if (!"relief".equals(style) && !"retro7".equals(style) && !"classic".equals(style))
            throw new JSONException("Stile non valido.");
        retro = "retro7".equals(style);
        classic = "classic".equals(style);
        ThemeProfile base = retro ? RETRO7 : (classic ? CLASSIC : RELIEF);
        String shape = json.has("tachometer") ? exactString(json, "tachometer") : (base.hook ? "hook" : "straight");
        if (!"hook".equals(shape) && !"straight".equals(shape)) throw new JSONException("Contagiri non valido.");
        hook = "hook".equals(shape);
        JSONObject c = json.has("colors") ? json.getJSONObject("colors") : new JSONObject();
        keys(c, PALETTE_KEYS);
        background = color(c, "background", base.background);
        panelTop = color(c, "panelTop", base.panelTop);
        panelBottom = color(c, "panelBottom", base.panelBottom);
        accent = color(c, "accent", base.accent);
        gear = color(c, "gear", base.gear);
        track = color(c, "track", base.track);
        speedColor = color(c, "speed", SPEED_WHITE);
        readoutColor = color(c, "readouts", classic ? defaultReadoutColor(background) : SPEED_WHITE);
        rpmTipColor = color(c, "rpmTip", 0);
        JSONObject l = json.has("layout") ? json.getJSONObject("layout") : new JSONObject();
        keys(l, "speedX", "rpmX", "gearX", "speedSize", "gearSize", "segments", "lean");
        speedX = number(l, "speedX", RELIEF.speedX, 433, 477);
        rpmX = number(l, "rpmX", RELIEF.rpmX, 173, 228);
        gearX = number(l, "gearX", RELIEF.gearX, 744, 799);
        speedSize = number(l, "speedSize", RELIEF.speedSize, 105, 150);
        gearSize = number(l, "gearSize", RELIEF.gearSize, 70, 105);
        segments = number(l, "segments", RELIEF.segments, 24, 48);
        lean = number(l, "lean", RELIEF.lean, 5, 24);
    }

    static ThemeProfile parse(JSONObject json) throws JSONException {
        return new ThemeProfile(json);
    }

    int[] palette() {
        return new int[]{background, panelTop, panelBottom, accent, gear, track, speedColor, readoutColor, rpmTipColor};
    }

    static final int LIGHT_INK = 0xff161c22;
    static final int LIGHT_LABEL = 0xff39444f;

    static int[] classicDayPalette() {
        return new int[]{0xffedf0f3, 0xffdce2e8, 0xffe6ebf0, 0xffa53a00,
                LIGHT_INK, 0xffa9b5c1, LIGHT_INK, LIGHT_INK, 0xff000000};
    }

    boolean builtIn() { return this == CLASSIC || this == RELIEF || this == RETRO7; }

    int[] defaultDayPalette() {
        if (this == CLASSIC) return classicDayPalette();
        if (this == RELIEF) return new int[]{0xffedf0f3, 0xfff9fafb, 0xffd5dde5, 0xffa53a00,
                LIGHT_INK, 0xffa9b5c1, LIGHT_INK, LIGHT_INK, 0xff000000};
        if (this == RETRO7) return new int[]{0xffe6ebf0, 0xfffafbfc, 0xffdce3e9, 0xffa53a00,
                LIGHT_INK, 0xff99a8b6, LIGHT_INK, LIGHT_INK, 0xff000000};
        return palette();
    }

    static int defaultReadoutColor(int background) { return lightSurface(background) ? LIGHT_INK : SPEED_WHITE; }

    static boolean lightSurface(int color) { return luminance(color) >= .53; }

    boolean hasReadableContrast() {
        return readablePalette(palette(), classic);
    }

    static boolean readablePalette(int[] p) { return readablePalette(p, false); }

    static boolean readablePalette(int[] p, boolean classic) {
        int label = lightSurface(p[0]) ? LIGHT_LABEL : 0xffaab8c4;
        return contrast(label, p[0]) >= 4.5 && contrast(label, p[1]) >= 4.5
                && contrast(label, p[2]) >= 4.5 && contrast(p[3], p[0]) >= 4.5
                && contrast(p[4], p[1]) >= 4.5 && contrast(p[4], p[2]) >= 4.5
                && contrast(p[6], p[0]) >= 4.5 && contrast(p[6], p[1]) >= 4.5
                && contrast(p[6], p[2]) >= 4.5 && contrast(p[7], p[0]) >= 4.5
                && contrast(p[7], p[1]) >= 4.5 && contrast(p[7], p[2]) >= 4.5;
    }

    JSONObject asJson(String newName, int[] p) throws JSONException {
        JSONObject c = new JSONObject(), l = new JSONObject();
        for (int i = 0; i < PALETTE_KEYS.length; i++)
            if (i != RPM_TIP_COLOR || p[i] != 0) c.put(PALETTE_KEYS[i], hex(p[i]));
        l.put("speedX", speedX).put("rpmX", rpmX).put("gearX", gearX)
                .put("speedSize", speedSize).put("gearSize", gearSize)
                .put("segments", segments).put("lean", lean);
        JSONObject result = new JSONObject().put("schema", 1).put("name", newName)
                .put("style", retro ? "retro7" : (classic ? "classic" : "relief"))
                .put("tachometer", hook ? "hook" : "straight").put("colors", c).put("layout", l);
        JSONObject sizes = new JSONObject();
        for (DashType section : DashType.values()) {
            int value = typeSizes[section.ordinal()];
            if (value != DashType.DEFAULT) sizes.put(section.key, value);
        }
        if (sizes.length() != 0) result.put("typeSizes", sizes);
        return result;
    }

    boolean sameLayout(ThemeProfile other) {
        return other != null && hook == other.hook && retro == other.retro && classic == other.classic
                && speedX == other.speedX && rpmX == other.rpmX && gearX == other.gearX
                && speedSize == other.speedSize && gearSize == other.gearSize
                && segments == other.segments && lean == other.lean
                && Arrays.equals(typeSizes, other.typeSizes);
    }

    ThemeProfile preview(int[] palette) { return new ThemeProfile(this, palette, typeSizes); }
    ThemeProfile withTypeSizes(int[] sizes) { return new ThemeProfile(this, palette(), sizes); }

    private ThemeProfile(ThemeProfile base, int[] p, int[] sizes) {
        typeSizes = sizes.clone();
        name = base.name;
        retro = base.retro; classic = base.classic; hook = base.hook;
        speedX = base.speedX; rpmX = base.rpmX; gearX = base.gearX;
        speedSize = base.speedSize; gearSize = base.gearSize; segments = base.segments; lean = base.lean;
        background = p[0]; panelTop = p[1]; panelBottom = p[2]; accent = p[3];
        gear = p[4]; track = p[5]; speedColor = p[6]; readoutColor = p[7];
        rpmTipColor = p[RPM_TIP_COLOR];
    }

    static String hex(int color) {
        return String.format(java.util.Locale.ROOT, "#%06X", color & 0x00ffffff);
    }

    static JSONObject decode(String text) throws JSONException {
        // Stream a strict, shallow set of objects. Arrays, duplicate keys, scripts,
        // nested structures and any trailing text are not part of this format.
        try (JsonReader in = new JsonReader(new StringReader(text))) {
            JSONObject out = object(in, 0);
            if (in.peek() != JsonToken.END_DOCUMENT) throw new JSONException("Dati oltre il tema.");
            return out;
        } catch (IOException | IllegalStateException | NumberFormatException bad) {
            throw new JSONException("Tema JSON non valido.");
        }
    }

    private static JSONObject object(JsonReader in, int depth) throws IOException, JSONException {
        JSONObject out = new JSONObject();
        in.beginObject();
        while (in.hasNext()) {
            String key = in.nextName();
            if (out.has(key)) throw new JSONException("Chiave duplicata.");
            switch (in.peek()) {
                case BEGIN_OBJECT:
                    if (depth != 0) throw new JSONException("Oggetto annidato.");
                    out.put(key, object(in, 1));
                    break;
                case STRING:
                    out.put(key, in.nextString());
                    break;
                case NUMBER:
                    String token = in.nextString();
                    if (!token.matches("-?(0|[1-9][0-9]*)")) throw new JSONException("Valore non intero.");
                    out.put(key, Integer.parseInt(token));
                    break;
                default:
                    throw new JSONException("Tipo JSON non valido per un tema.");
            }
        }
        in.endObject();
        return out;
    }

    private static String exactString(JSONObject o, String k) throws JSONException {
        Object value = o.get(k);
        if (!(value instanceof String)) throw new JSONException(k + ": testo richiesto.");
        return (String) value;
    }

    private static int number(JSONObject o, String k, int fallback, int min, int max) throws JSONException {
        if (!o.has(k)) return fallback;
        Object obj = o.get(k);
        if (!(obj instanceof Integer) && !(obj instanceof Long))
            throw new JSONException(k + ": numero intero richiesto.");
        long n = ((Number) obj).longValue();
        if (n < min || n > max) throw new JSONException(k + ": usa un valore da " + min + " a " + max + ".");
        return (int) n;
    }

    private static int color(JSONObject o, String k, int fallback) throws JSONException {
        if (!o.has(k)) return fallback;
        String s = exactString(o, k);
        if (!s.matches("#[0-9a-fA-F]{6}")) throw new JSONException(k + ": colore richiesto come #RRGGBB.");
        return Color.parseColor(s);
    }

    static double contrast(int a, int b) {
        double aa = luminance(a) + .05, bb = luminance(b) + .05;
        return Math.max(aa, bb) / Math.min(aa, bb);
    }

    private static double luminance(int color) {
        return .2126 * linear((color >>> 16) & 255) + .7152 * linear((color >>> 8) & 255)
                + .0722 * linear(color & 255);
    }

    private static double linear(int c) {
        double x = c / 255.0;
        return x <= .04045 ? x / 12.92 : Math.pow((x + .055) / 1.055, 2.4);
    }

    private static void keys(JSONObject o, String... allowed) throws JSONException {
        for (Iterator<String> it = o.keys(); it.hasNext();) {
            if (!Arrays.asList(allowed).contains(it.next())) throw new JSONException("Chiave del tema sconosciuta.");
        }
    }
}
