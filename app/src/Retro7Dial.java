package it.antoniogiudice.ktm690dash;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

final class Retro7Dial {
    static final float TRIP_X = 440, TRIP_LEFT = 368, TRIP_TOP = 317,
            TRIP_RIGHT = 512, TRIP_BOTTOM = 356;
    private static final float CX = 440, CY = 204;
    private static final float RIM_OUTER = 197, RIM_INNER = 171, RIM_FACE = 192;
    private static final float SPEED_RIGHT = 508;
    private static final float ARC_START = 136, ARC_SWEEP = 268;
    private static final float GEAR_LEFT = 542, GEAR_TOP = 161, GEAR_RIGHT = 587, GEAR_BOTTOM = 231;
    private static final int TEXT = 0xfff2f6f8, MUTED = 0xff9aa9b8, RED = 0xffff5056,
            OFF = 0xff71818d, GREEN = 0xff70de95;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Typeface digits, labels, logo, neutral;
    private final Rect gearInk = new Rect();
    private final float gearInkHeight;
    private final Drawable batteryIcon, coolantIcon, fuelIcon, engineIcon, standIcon;
    private ThemeProfile theme;
    private final Path[] dialDark, dialFaces, tps = new Path[7], coolantMarks = new Path[7];
    private final Path tip = new Path(), tipFace = new Path(), throttleIcon = new Path();
    private final RectF out = new RectF(), in = new RectF();
    private RadialGradient glow;
    private int ink, mutedInk, dangerInk, neutralInk;
    private final float speedFontSize;

    Retro7Dial(ThemeProfile theme, Typeface digits, Typeface label, Typeface number,
              Drawable battery, Drawable coolant, Drawable fuel, Drawable engine, Drawable stand) {
        this.theme = theme; this.digits = digits; labels = label;
        logo = Typeface.create(number, Typeface.BOLD_ITALIC);
        neutral = Typeface.create(number, Typeface.BOLD);
        batteryIcon = battery; coolantIcon = coolant; fuelIcon = fuel; engineIcon = engine; standIcon = stand;
        applyPalette(theme);

        p.setTypeface(digits);
        p.setTextSize(126);
        speedFontSize = 126f * Math.min(1, 203f / Math.max(1f, p.measureText("888")));

        p.setTextSize(51);
        p.getTextBounds("8", 0, 1, gearInk);
        gearInkHeight = gearInk.height();

        int n = theme.segments;
        dialDark = new Path[n]; dialFaces = new Path[n];
        for (int i = 0; i < n; i++) {
            float a = dialStart(i), span = dialEnd(i) - a;
            dialDark[i] = new Path(); dialFaces[i] = new Path();
            wedge(dialDark[i], CX, CY, RIM_OUTER, RIM_INNER, a, span);
            wedge(dialFaces[i], CX, CY, RIM_OUTER, RIM_FACE, a, span);
        }
        for (int i = 0; i < tps.length; i++) {
            tps[i] = new Path(); coolantMarks[i] = new Path();
            wedge(tps[i], 198, 180, 119, 111, 143 + 10.6f * i, 8.7f);
            wedge(coolantMarks[i], 682, 180, 119, 111, 37 - 10.6f * i, -8.7f);
        }
        throttleIcon.addCircle(166, 151, 10.5f, Path.Direction.CW);
        throttleIcon.moveTo(158, 159); throttleIcon.lineTo(174, 143);
        throttleIcon.addCircle(166, 151, 3f, Path.Direction.CW);
    }

    void applyPalette(ThemeProfile profile) {
        theme = profile;
        int face = blend(theme.background, theme.panelTop, .95f);
        boolean light = ThemeProfile.lightSurface(face);
        ink = PaletteFade.legible(light ? ThemeProfile.LIGHT_INK : TEXT, face);
        mutedInk = PaletteFade.legible(light ? ThemeProfile.LIGHT_LABEL : MUTED, face);
        dangerInk = PaletteFade.legible(light ? 0xffaa2420 : RED, face);
        neutralInk = PaletteFade.legible(ThemeProfile.lightSurface(theme.panelBottom) ? 0xff216739 : GREEN,
                theme.panelBottom);
        glow = new RadialGradient(CX, CY + 13, 332,
                new int[] {blend(theme.background, theme.panelTop, .95f), theme.background},
                new float[] {0, 1}, Shader.TileMode.CLAMP);
    }

    private float dialStart(int i) { return ARC_START + i * (ARC_SWEEP / theme.segments) + .55f; }
    private float dialEnd(int i) { return ARC_START + (i + 1) * (ARC_SWEEP / theme.segments) - .55f; }

    private void wedge(Path d, float cx, float cy, float outer, float inner, float angle, float span) {
        out.set(cx - outer, cy - outer, cx + outer, cy + outer);
        in.set(cx - inner, cy - inner, cx + inner, cy + inner);
        d.rewind();
        d.arcTo(out, angle, span, true);
        d.arcTo(in, angle + span, -span, false);
        d.close();
    }

    void draw(Canvas c, double barRpm, int tipColor, float tipLength, Double throttle, String speed, String gear,
              GearMotion gearMotion, Double coolant, String voltage, boolean adapterVoltage,
              String clock, String trip, int tripNumber, String tripFlash, long now,
              int flags, Boolean mil, Boolean stand, Boolean reserve, boolean exactTripZero) {
        p.setColor(theme.background);
        p.setShader(glow);
        c.drawPaint(p);
        p.setShader(null);
        header(c, voltage, adapterVoltage, clock);
        tach(c, barRpm, tipColor, tipLength);
        gauges(c, throttle, coolant);
        text(c, "RPM × 1000", CX, 142, 11.5f, mutedInk, labels, Paint.Align.CENTER);
        // DSEG has tabular digits. A right anchor adds hundreds on the left
        // without moving the tens, units, or the fixed km/h label.
        if ("-".equals(speed)) displayNumber(c, speed, CX, 252, theme.font(DashType.SPEED, speedFontSize), theme.speedColor, Paint.Align.CENTER);
        else displayNumber(c, speed, SPEED_RIGHT, 252, theme.font(DashType.SPEED, speedFontSize), theme.speedColor, Paint.Align.RIGHT);
        text(c, "km/h", CX, 280, 18, theme.accent == ThemeProfile.RETRO7.accent ? ink : theme.accent,
                labels, Paint.Align.CENTER);
        gear(c, gear, gearMotion, now);
        trip(c, exactTripZero ? "0" : trip, tripNumber, tripFlash);
        float start = 22;
        if (WarningLamps.enabled(flags, WarningLamps.FUEL))
            icon(c, fuelIcon, start, 311, 22, Boolean.TRUE.equals(reserve) ? theme.accent : OFF);
        if (WarningLamps.enabled(flags, WarningLamps.ENGINE))
            icon(c, engineIcon, start + 35, 311, 22, Boolean.TRUE.equals(mil) ? theme.accent : OFF);
        if (WarningLamps.enabled(flags, WarningLamps.SIDESTAND))
            icon(c, standIcon, start + 70, 311, 22, Boolean.TRUE.equals(stand) ? theme.accent : OFF);
    }

    private void header(Canvas c, String voltage, boolean adapterVoltage, String clock) {
        float dash = text(c, "Dash", 18, 30, 34, ink, logo, Paint.Align.LEFT);
        text(c, "OS", 18 + dash, 30, 34, theme.accent, logo, Paint.Align.LEFT);
        icon(c, batteryIcon, 667, 8, 24, ink);
        displayNumber(c, voltage, 746, 28, theme.font(DashType.BATTERY, 27), theme.readoutColor, Paint.Align.RIGHT);
        text(c, "V", 753, 27, 16, theme.readoutColor, labels, Paint.Align.LEFT);
        if (adapterVoltage) text(c, "ADATT.", 717, 41, 8, mutedInk, labels, Paint.Align.CENTER);
        line(c, 773, 6, 773, 30, theme.track, 1);
        String time = clock.trim();
        int suffix = time.indexOf(' ');
        String numerical = suffix < 0 ? time : time.substring(0, suffix);
        if (!numerical.matches("[\\p{Nd}:]+")) {
            int m = numerical.length();
            while (m > 0) {
                char ch = numerical.charAt(m - 1);
                if (Character.isDigit(ch) || ch == ':') break;
                m--;
            }
            if (m < numerical.length()) {
                suffix = m;
                numerical = numerical.substring(0, m);
            }
        }
        displayNumber(c, numerical, 858, 28, theme.font(DashType.CLOCK, 26), theme.readoutColor, Paint.Align.RIGHT);
        if (suffix >= 0)
            text(c, time.substring(suffix).trim(), 858, 39, 8, theme.readoutColor, labels, Paint.Align.RIGHT);
    }

    private void tach(Canvas c, double rpm, int tipColor, float tipLength) {
        float upto = ARC_START + ARC_SWEEP * (float) TachoScale.fill(rpm);
        int frontSegment = Math.min(dialDark.length - 1, (int) ((upto - ARC_START) * dialDark.length / ARC_SWEEP));
        float front = upto < dialStart(frontSegment) && frontSegment > 0
                ? dialEnd(frontSegment - 1) : Math.min(upto, dialEnd(frontSegment));
        float capAngle = (float) Math.toDegrees(tipLength / ((RIM_INNER + RIM_OUTER) * .5f));
        for (int i = 0; i < dialDark.length; i++) {
            float a = dialStart(i), end = dialEnd(i);
            boolean red = TachoScale.isRedSegment(i, theme.segments);
            int dark = red ? 0xff672930 : theme.track;
            int lit = red ? RED : theme.accent;
            fill(c, dialDark[i], dark);
            fill(c, dialFaces[i], blend(dark, TEXT, .12f));
            if (upto >= end) {
                fill(c, dialDark[i], lit);
                fill(c, dialFaces[i], blend(lit, TEXT, .22f));
            } else if (upto > a) {
                wedge(tip, CX, CY, RIM_OUTER, RIM_INNER, a, upto - a);
                wedge(tipFace, CX, CY, RIM_OUTER, RIM_FACE, a, upto - a);
                fill(c, tip, lit); fill(c, tipFace, blend(lit, TEXT, .22f));
            }
            float capA = Math.max(a, front - capAngle), capB = Math.min(end, front);
            if (capB > capA) {
                wedge(tip, CX, CY, RIM_OUTER, RIM_INNER, capA, capB - capA);
                fill(c, tip, tipColor);
            }
        }
        for (int i = 0; i <= TachoScale.MAX_MARK; i++) {
            double a = Math.toRadians(ARC_START + i * ARC_SWEEP / TachoScale.MAX_MARK);
            float x = (float) Math.cos(a), y = (float) Math.sin(a);
            boolean labelled = i % 2 == 0 || i == TachoScale.MAX_MARK;
            line(c, CX + x * (RIM_INNER - 8), CY + y * (RIM_INNER - 8), CX + x * (RIM_INNER - 2), CY + y * (RIM_INNER - 2), OFF, labelled ? 1.65f : 1);
            if (labelled) text(c, Integer.toString(i), CX + x * (RIM_INNER - 15), CY + y * (RIM_INNER - 15) + 5.2f,
                    theme.font(DashType.RPM, 16), TachoScale.isRedMark(i) ? dangerInk : ink, labels, Paint.Align.CENTER);
        }
    }

    private void gauges(Canvas c, Double throttle, Double coolant) {
        lineArc(c, 198, 180, 125, 141, 78, OFF);
        lineArc(c, 682, 180, 125, -39, 78, OFF);
        double throttleFill = throttle == null ? 0 : Math.max(0, Math.min(1, throttle / 100));
        double tempFill = coolant == null ? 0 : Math.max(0, Math.min(1, (coolant - 20) / 78));
        for (int i = 0; i < tps.length; i++) {
            fill(c, tps[i], theme.track);
            fill(c, coolantMarks[i], i == coolantMarks.length - 1
                    ? (coolant != null && coolant > 98 ? RED : 0xff6d2933) : theme.track);
            float a = (float)Math.max(0, Math.min(1, throttleFill * tps.length - i));
            float b = (float)Math.max(0, Math.min(1, tempFill * (coolantMarks.length - 1) - i));
            if (a > 0) {
                wedge(tip, 198, 180, 119, 111, 143 + 10.6f * i, a * 8.7f);
                fill(c, tip, ink);
            }
            if (b > 0 && i < coolantMarks.length - 1) {
                wedge(tip, 682, 180, 119, 111, 37 - 10.6f * i, -b * 8.7f);
                fill(c, tip, ink);
            }
        }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(ink);
        c.drawPath(throttleIcon, p); p.setStyle(Paint.Style.FILL);
        icon(c, coolantIcon, 702, 136, 27, ink);
        displayNumber(c, throttle == null ? "-" : Long.toString(Math.round(throttle)), 176, 199, theme.font(DashType.THROTTLE, 31), ink, Paint.Align.RIGHT);
        text(c, "%", 178, 195, 13, ink, labels, Paint.Align.LEFT);
        displayNumber(c, coolant == null ? "-" : Long.toString(Math.round(coolant)), 727, 199, theme.font(DashType.TEMP, 31), theme.readoutColor, Paint.Align.RIGHT);
        text(c, "°C", 729, 195, 13, theme.readoutColor, labels, Paint.Align.LEFT);
        text(c, "FARFALLA", 166, 219, 10, mutedInk, labels, Paint.Align.CENTER);
        text(c, "LIQUIDO", 716, 219, 10, mutedInk, labels, Paint.Align.CENTER);
    }

    private void gear(Canvas c, String current, GearMotion motion, long now) {
        p.setColor(theme.panelBottom);
        c.drawRoundRect(GEAR_LEFT, GEAR_TOP, GEAR_RIGHT, GEAR_BOTTOM, 7, 7, p);
        strokeBox(c, GEAR_LEFT, GEAR_TOP, GEAR_RIGHT, GEAR_BOTTOM, 7, theme.track);
        float x = (GEAR_LEFT + GEAR_RIGHT) / 2f, y = (GEAR_TOP + GEAR_BOTTOM) / 2f;
        c.save();
        if (!motion.moving(now)) {
            gearNumber(c, current, x, y);
        } else {
            c.clipRect(GEAR_LEFT + 3, GEAR_TOP + 3, GEAR_RIGHT - 3, GEAR_BOTTOM - 3);
            float shift = motion.direction() * (GEAR_BOTTOM - GEAR_TOP - 6);
            float progress = motion.amount(now);
            gearNumber(c, motion.previous(), x, y - shift * progress);
            gearNumber(c, current, x, y + shift * (1 - progress));
        }
        c.restore();
    }

    private void gearNumber(Canvas c, String current, float x, float y) {
        boolean isNeutral = "N".equals(current);
        int digit = current.length() == 1 ? Character.digit(current.charAt(0), 10) : -1;
        String label = isNeutral ? "N" : digit >= 0 ? Integer.toString(digit) : "-";
        p.setTypeface(isNeutral ? neutral : digit >= 0 ? digits : labels);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(51);
        p.getTextBounds(label, 0, label.length(), gearInk);
        float maxWidth = GEAR_RIGHT - GEAR_LEFT - 10;
        float maxHeight = Math.min(gearInkHeight, GEAR_BOTTOM - GEAR_TOP - 12);
        // Keep the ink, not the advance box, centered; the DSEG italic bearings vary by digit.
        float fit = Math.min(maxWidth / Math.max(1, gearInk.width()),
                maxHeight / Math.max(1, gearInk.height()));
        if (digit < 0 && !isNeutral) fit = Math.min(fit, 1);
        fit = theme.font(DashType.GEAR, fit);
        p.setColor(isNeutral ? neutralInk : digit < 0 ? PaletteFade.legible(mutedInk, theme.panelBottom) : theme.gear);
        c.save();
        c.translate(x, y);
        c.scale(fit, fit);
        c.drawText(label, -(gearInk.left + gearInk.right) / 2f,
                -(gearInk.top + gearInk.bottom) / 2f, p);
        c.restore();
    }

    private void trip(Canvas c, String current, int number, String flash) {
        text(c, "TRIP " + number, TRIP_X, TRIP_TOP + 3, 12, ink, labels, Paint.Align.CENTER);
        String value = flash == null ? current : flash;
        displayNumber(c, value, TRIP_X + 19, TRIP_TOP + 32, theme.font(DashType.TRIP, 25), ink, Paint.Align.RIGHT);
        text(c, "km", TRIP_X + 27, TRIP_TOP + 31, 14, ink, labels, Paint.Align.LEFT);
    }

    private void icon(Canvas c, Drawable icon, float x, float y, int size, int color) {
        c.save(); c.translate(x, y); icon.setBounds(0, 0, size, size);
        icon.setTint(color); icon.draw(c); c.restore();
    }

    private float text(Canvas c, String s, float x, float y, float size, int color,
                       Typeface font, Paint.Align align) {
        p.setTypeface(font); p.setTextSize(size); p.setColor(color); p.setTextAlign(align);
        c.drawText(s, x, y, p); return p.measureText(s);
    }

    private void displayNumber(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        StringBuilder supported = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            int digit = Character.digit(ch, 10);
            if (digit >= 0) supported.append((char) ('0' + digit));
            else if (ch == '.' || ch == ',') supported.append('.');
            else if (ch == ':') supported.append(ch);
        }
        if (supported.length() == 0) text(c, "–", x, y, size, color, labels, align);
        else text(c, supported.toString(), x, y, size, color, digits, align);
    }

    private void fill(Canvas c, Path shape, int color) { p.setColor(color); c.drawPath(shape, p); }
    private void line(Canvas c, float x, float y, float xx, float yy, int color, float w) {
        p.setColor(color); p.setStrokeWidth(w); c.drawLine(x, y, xx, yy, p);
    }
    private void lineArc(Canvas c, float x, float y, float r, float start, float sweep, int color) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(color);
        c.drawArc(x - r, y - r, x + r, y + r, start, sweep, false, p);
        p.setStyle(Paint.Style.FILL);
    }
    private void strokeBox(Canvas c, float x, float y, float r, float b, float radius, int color) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(color);
        c.drawRoundRect(x, y, r, b, radius, radius, p); p.setStyle(Paint.Style.FILL);
    }
    private static int blend(int a, int b, float amount) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * amount),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * amount),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * amount));
    }
}
