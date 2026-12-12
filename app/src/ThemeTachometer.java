package it.antoniogiudice.ktm690dash;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Typeface;

/** Along-path segments cached for the background and complete fills; only the tip is rebuilt per frame. */
final class ThemeTachometer {
    private static final int EMPTY_RED = 0xff69413b;
    private static final int RED = 0xffff6257;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PathMeasure measure;
    private final float length;
    private final float half;
    private final int segments;
    private int accent, track, scaleInk, redInk;
    private float scaleFont;
    private final Path rim, recess;
    private final Path[] segmentsBase, segmentsFace, segmentHighlight;
    private final Path tip = new Path(), tipFace = new Path(), tipHighlight = new Path();
    private final float[] pos = new float[2], tangent = new float[2];
    private final float[] scaleX = new float[TachoScale.MAX_MARK + 1], scaleY = new float[TachoScale.MAX_MARK + 1];

    ThemeTachometer(ThemeProfile theme) {
        Path center = new Path();
        if (theme.hook) {
            center.moveTo(132, 306);
            // The old tight, discontinuous bend folded the offset edges over
            // each other. Use one tangent arc with clearance for the full rim.
            TachoElbow elbow = new TachoElbow(132, 306, 81, 272, 83 + theme.lean, 189);
            center.lineTo((float) elbow.inX, (float) elbow.inY);
            float r = (float) TachoElbow.RADIUS;
            float x = (float) elbow.cx, y = (float) elbow.cy;
            center.arcTo(new RectF(x - r, y - r, x + r, y + r),
                    (float) elbow.startDegrees, (float) elbow.sweepDegrees, false);
            float top = 83 + theme.lean;
            center.lineTo(top, 189);
            // Match the preceding line's tangent before transitioning to horizontal.
            center.cubicTo(top + (top - 81) * (32f / 83f), 157, 133, 120, 179, 120);
            center.lineTo(739, 120);
        } else {
            center.moveTo(34, 120); center.lineTo(827, 120);
        }
        measure = new PathMeasure(center, false);
        length = measure.getLength();
        half = theme.hook ? 15 : 14;
        segments = theme.segments;
        applyPalette(theme);
        rim = new Path();
        recess = new Path();
        fillPath(rim, 0, length, half + 6, -half - 6, 256);
        fillPath(recess, 1, length - 1, half + 4, -half - 4, 256);
        segmentsBase = new Path[segments];
        segmentsFace = new Path[segments];
        segmentHighlight = new Path[segments];
        for (int i = 0; i < segments; i++) {
            float a = start(i), b = end(i);
            segmentsBase[i] = new Path();
            segmentsFace[i] = new Path();
            segmentHighlight[i] = new Path();
            fillPath(segmentsBase[i], a, b, half, -half, 16);
            fillPath(segmentsFace[i], a, b, half, 4, 16);
            fillPath(segmentHighlight[i], a, b, half, half - 2, 16);
        }
        for (int i = 0; i <= TachoScale.MAX_MARK; i++) {
            float d = length * i / TachoScale.MAX_MARK;
            measure.getPosTan(d, pos, tangent);
            scaleX[i] = pos[0] + tangent[1] * (half + 17);
            scaleY[i] = pos[1] - tangent[0] * (half + 17) + 4;
        }
    }

    void applyPalette(ThemeProfile profile) {
        scaleFont = profile.font(DashType.RPM, 15);
        accent = profile.accent;
        track = profile.track;
        int surface = profile.background;
        boolean light = ThemeProfile.lightSurface(surface);
        scaleInk = PaletteFade.legible(light ? ThemeProfile.LIGHT_LABEL : 0xffcad5de, surface);
        redInk = PaletteFade.legible(light ? 0xffaa2420 : 0xffff9586, surface);
    }

    private float start(int i) { return length * i / segments + 1.4f; }
    private float end(int i) { return length * (i + 1) / segments - 1.4f; }

    private void edge(Path out, float distance, float offset, boolean first) {
        measure.getPosTan(distance, pos, tangent);
        float x = pos[0] + tangent[1] * offset, y = pos[1] - tangent[0] * offset;
        if (first) out.moveTo(x, y); else out.lineTo(x, y);
    }

    private void fillPath(Path out, float a, float b, float upper, float lower, int points) {
        out.rewind();
        for (int i = 0; i <= points; i++) edge(out, a + (b - a) * i / points, upper, i == 0);
        for (int i = points; i >= 0; i--) edge(out, a + (b - a) * i / points, lower, false);
        out.close();
    }

    private void fill(Canvas c, Path p, int color) {
        paint.setColor(color);
        c.drawPath(p, paint);
    }

    void draw(Canvas c, double amount, Typeface font, int tipColor, float tipLength) {
        fill(c, rim, 0xff505a64);
        fill(c, recess, 0xff0a0c0e);
        double value = Math.max(0, Math.min(1, amount));
        float last = (float) (length * value);
        int frontSegment = Math.min(segments - 1, (int) (last * segments / length));
        float front = last < start(frontSegment) && frontSegment > 0
                ? end(frontSegment - 1) : Math.min(last, end(frontSegment));
        for (int i = 0; i < segments; i++) {
            boolean red = TachoScale.isRedSegment(i, segments);
            int empty = red ? EMPTY_RED : track;
            int lit = red ? RED : accent;
            fill(c, segmentsBase[i], empty);
            fill(c, segmentsFace[i], mixWhite(empty, .1f));
            fill(c, segmentHighlight[i], mixWhite(empty, .24f));
            float a = start(i), b = end(i);
            if (last >= b) {
                fill(c, segmentsBase[i], lit);
                fill(c, segmentsFace[i], mixWhite(lit, .22f));
                fill(c, segmentHighlight[i], mixWhite(lit, .45f));
            } else if (last > a) {
                fillPath(tip, a, last, half, -half, 12);
                fillPath(tipFace, a, last, half, 4, 12);
                fillPath(tipHighlight, a, last, half, half - 2, 12);
                fill(c, tip, lit);
                fill(c, tipFace, mixWhite(lit, .22f));
                fill(c, tipHighlight, mixWhite(lit, .45f));
            }
            float capA = Math.max(a, front - tipLength), capB = Math.min(b, front);
            if (capB > capA) {
                fillPath(tip, capA, capB, half, -half, 8);
                fill(c, tip, tipColor);
            }
        }
        paint.setTypeface(font);
        paint.setTextSize(scaleFont);
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i <= TachoScale.MAX_MARK; i++) {
            paint.setColor(TachoScale.isRedMark(i) ? redInk : scaleInk);
            c.drawText(Integer.toString(i), scaleX[i], scaleY[i], paint);
        }
    }

    static int mixWhite(int c, float f) {
        return Color.rgb((int) (Color.red(c) + (255 - Color.red(c)) * f),
                (int) (Color.green(c) + (255 - Color.green(c)) * f),
                (int) (Color.blue(c) + (255 - Color.blue(c)) * f));
    }
}
