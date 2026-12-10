package it.antoniogiudice.ktm690dash;

import android.content.SharedPreferences;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A bounded, private history of already-received telemetry; never polls the adapter. */
final class RideChart {
    static final String LAST_KEY = "stats_last_chart_v1";
    private static final int CAPACITY = 6 * 60 * 60;
    // Allow normal code/transport jitter, but avoid interpolating after a missing sample.
    static final long BREAK_MS = 2300;
    final List<Point> points;

    private RideChart(List<Point> points) {
        this.points = Collections.unmodifiableList(new ArrayList<>(points));
    }

    static final class Point {
        final long ms;
        final Double speed, rpm, coolant, km;
        final boolean partial;
        Point(long ms, Double speed, Double rpm, Double coolant) {
            this(ms, speed, rpm, coolant, null, false);
        }
        Point(long ms, Double speed, Double rpm, Double coolant, Double km, boolean partial) {
            this.ms = ms;
            this.speed = finite(speed);
            this.rpm = finite(rpm);
            this.coolant = finite(coolant);
            this.km = finite(km);
            this.partial = partial;
        }

        Double value(int metric) {
            return metric == 0 ? speed : metric == 1 ? rpm : coolant;
        }

        private static Double finite(Double value) {
            return value != null && Double.isFinite(value) ? value : null;
        }
    }

    static final class Recorder {
        private final ArrayDeque<Point> points = new ArrayDeque<>();
        private long origin = -1;
        private long lastAccepted = -1;
        private Double previousSpeed;
        private long previousMs;
        private double km;
        private boolean partial;

        void sample(long ms, Double speed, Double rpm, Double coolant) {
            if (origin >= 0 && ms <= previousMs) return;
            if (speed == null || !Double.isFinite(speed) || speed < 0) {
                if (origin >= 0) {
                    previousSpeed = null;
                    previousMs = ms;
                    partial = true;
                }
                // Register explicit loss even within a sample period. No bridge on reconnect.
                if (!points.isEmpty() && points.peekLast().speed != null && ms > lastAccepted) {
                    append(new Point(ms - origin, null, null, null));
                    lastAccepted = ms;
                }
                return;
            }
            if (origin < 0) {
                if (speed <= 0) return; // match the ride starting with movement
                origin = ms;
            }
            boolean reconnect = previousSpeed == null;
            if (!reconnect) {
                long delta = ms - previousMs;
                if (delta <= BREAK_MS) km += (previousSpeed + speed) * 0.5 * delta / 3_600_000;
                else partial = true;
            }
            previousSpeed = speed;
            previousMs = ms;
            if (!reconnect && lastAccepted >= 0 && ms - lastAccepted < 1000) return;
            append(new Point(ms - origin, speed, rpm, coolant, km, partial));
            lastAccepted = ms;
        }

        private void append(Point point) {
            if (points.size() == CAPACITY) points.removeFirst();
            points.addLast(point);
        }

        RideChart snapshot() {
            return new RideChart(new ArrayList<>(points));
        }

        void finish(SharedPreferences.Editor editor, boolean completed) {
            if (completed) {
                if (points.isEmpty()) editor.remove(LAST_KEY);
                else editor.putString(LAST_KEY, snapshot().encode());
            }
            points.clear();
            origin = lastAccepted = -1;
            previousSpeed = null;
            km = 0;
            partial = false;
        }
    }

    static RideChart load(SharedPreferences prefs) {
        try {
            return decode(prefs.getString(LAST_KEY, ""));
        } catch (ClassCastException invalid) {
            return decode("");
        }
    }

    String encode() {
        StringBuilder out = new StringBuilder(points.size() * 24);
        for (Point p : points) {
            out.append(p.ms);
            for (int metric = 0; metric < 3; metric++) {
                out.append(',');
                Double value = p.value(metric);
                if (value != null) out.append(Math.round(value));
            }
            if (p.km != null) out.append(',').append(Math.round(p.km * 1000)).append(',').append(p.partial ? '1' : '0');
            out.append('\n');
        }
        return out.toString();
    }

    static RideChart decode(String text) {
        if (text == null || text.isEmpty() || text.length() > CAPACITY * 65)
            return new RideChart(Collections.emptyList());
        List<Point> points = new ArrayList<>();
        long previous = -1;
        try {
            for (String line : text.split("\\n")) {
                String[] parts = line.split(",", -1);
                if ((parts.length != 4 && parts.length != 6) || points.size() == CAPACITY) throw new IllegalArgumentException();
                long ms = Long.parseLong(parts[0]);
                if (ms <= previous || ms > 365L * 24 * 60 * 60 * 1000) throw new IllegalArgumentException();
                Double km = null;
                boolean partial = false;
                if (parts.length == 6) {
                    long metres = Long.parseLong(parts[4]);
                    if (metres < 0 || !("0".equals(parts[5]) || "1".equals(parts[5]))) throw new IllegalArgumentException();
                    km = metres / 1000.0;
                    partial = "1".equals(parts[5]);
                }
                points.add(new Point(ms, parse(parts[1]), parse(parts[2]), parse(parts[3]), km, partial));
                previous = ms;
            }
        } catch (IllegalArgumentException invalid) {
            return new RideChart(Collections.emptyList());
        }
        return new RideChart(points);
    }

    private static Double parse(String value) {
        return value.isEmpty() ? null : (double) Long.parseLong(value);
    }

    static boolean connects(Point before, Point after, int metric) {
        return before != null && before.value(metric) != null && after.value(metric) != null
                && after.ms > before.ms && after.ms - before.ms <= BREAK_MS;
    }

    static final class Distance {
        final double km;
        final boolean partial;
        Distance(double km, boolean partial) { this.km = km; this.partial = partial; }
    }

    Distance distanceAt(long seekMs) {
        int i = firstAtOrAfter(seekMs);
        if (i == points.size()) return null;
        Point after = points.get(i);
        if (after.km == null) return null;
        if (after.ms == seekMs) return new Distance(after.km, after.partial);
        if (i == 0) return null;
        Point before = points.get(i - 1);
        if (before.km == null || !connects(before, after, 0) || before.partial != after.partial) return null;
        double fraction = (seekMs - before.ms) / (double) (after.ms - before.ms);
        return new Distance(before.km + (after.km - before.km) * fraction, before.partial);
    }

    private int firstAtOrAfter(long seekMs) {
        int first = 0, end = points.size();
        while (first < end) {
            int middle = (first + end) / 2;
            if (points.get(middle).ms < seekMs) first = middle + 1;
            else end = middle;
        }
        return first;
    }

    /** At the cursor, never substitute a distant reading for a gap. */
    Point nearest(long seekMs) {
        int first = firstAtOrAfter(seekMs);
        Point before = first > 0 ? points.get(first - 1) : null;
        Point after = first < points.size() ? points.get(first) : null;
        Point closest = before == null ? after : after == null ? before
                : seekMs - before.ms < after.ms - seekMs ? before : after;
        return closest != null && Math.abs(closest.ms - seekMs) <= 1000 ? closest : null;
    }

    static RideChart demo() {
        Recorder recorder = new Recorder();
        for (int second = 0; second <= 210; second++) {
            double swell = (Math.sin(second / 14.0 - 1.5) + 1) / 2;
            double rhythm = Math.sin(second / 4.0);
            boolean gap = second >= 91 && second <= 104;
            recorder.sample(second * 1000L,
                    gap ? null : swell * 124 + rhythm * 5 + 6,
                    gap ? null : 1600 + swell * 5900 + rhythm * 480,
                    gap ? null : 69 + (1 - Math.exp(-second / 83.0)) * 29 - swell * 4);
        }
        return recorder.snapshot();
    }
}
