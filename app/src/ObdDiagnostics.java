package it.antoniogiudice.ktm690dash;

import java.util.Arrays;
import static it.antoniogiudice.ktm690dash.Telemetry.Metric;

/** Small, in-memory, passive summary; all timings use the same monotonic clock. */
final class ObdDiagnostics {
    static final Metric[] METRICS = {Metric.GEAR, Metric.RPM, Metric.SPEED};
    enum Result { OK, TIMEOUT, MISSING, IO_ERROR }
    private final Channel[] channels = {new Channel(), new Channel(), new Channel()};

    static long now() { return System.nanoTime() / 1_000_000; }

    private static int index(Metric metric) {
        for (int i = 0; i < METRICS.length; i++) if (METRICS[i] == metric) return i;
        return -1;
    }

    synchronized void completed(Metric metric, long startedMs, long decodedMs, Result result) {
        int i = index(metric);
        if (i < 0 || decodedMs < startedMs) return;
        Channel c = channels[i];
        switch (result) {
            case OK:
                c.received++;
                c.decode.add(decodedMs - startedMs);
                if (c.previous >= 0) c.interval.add(decodedMs - c.previous);
                c.previous = decodedMs;
                c.ready = decodedMs;
                c.readyStarted = startedMs;
                break;
            case TIMEOUT: c.timeouts++; break;
            case MISSING: c.missing++; break;
            case IO_ERROR: c.errors++; break;
        }
    }

    synchronized void applied(Metric metric, boolean hasValue, long enqueuedMs) {
        int i = index(metric);
        if (i < 0) return;
        Channel c = channels[i];
        if (!hasValue) {
            c.applied = -1;
        } else if (c.ready >= 0 && c.ready <= enqueuedMs) {
            c.applied = c.ready;
            c.appliedStarted = c.readyStarted;
            c.ready = -1;
        }
    }

    synchronized void frameDrawn() { frameDrawn(now()); }
    synchronized void frameDrawn(long at) {
        for (Channel c : channels) {
            if (c.applied >= 0 && at >= c.applied) {
                c.decodedToDraw.add(at - c.applied);
                c.full.add(at - c.appliedStarted);
                c.applied = -1;
            }
        }
    }

    synchronized void connectionBoundary() {
        for (Channel c : channels) c.previous = c.ready = c.applied = -1;
    }

    synchronized void reset() {
        for (int i = 0; i < channels.length; i++) channels[i] = new Channel();
    }

    synchronized Row[] snapshot() {
        Row[] rows = new Row[channels.length];
        for (int i = 0; i < rows.length; i++) rows[i] = new Row(channels[i]);
        return rows;
    }

    private static final class Channel {
        final Window interval = new Window(), decode = new Window();
        final Window decodedToDraw = new Window(), full = new Window();
        long received, timeouts, missing, errors;
        long previous = -1, ready = -1, readyStarted, applied = -1, appliedStarted;
    }

    private static final class Window {
        private final long[] values = new long[120];
        private int size, next;

        void add(long ms) {
            if (ms < 0) return;
            values[next] = ms;
            next = (next + 1) % values.length;
            size = Math.min(size + 1, values.length);
        }

        long[] summary() {
            if (size == 0) return new long[] {-1, -1};
            long[] sorted = Arrays.copyOf(values, size);
            Arrays.sort(sorted);
            long median = sorted[(size-1)/2] + (sorted[size/2] - sorted[(size-1)/2]) / 2;
            return new long[] {median, sorted[(size * 95 + 99) / 100 - 1]};
        }
    }

    static final class Row {
        final long received, timeouts, missing, errors;
        final long[] interval, decode, decodedToDraw, full;
        Row(Channel c) {
            received = c.received; timeouts = c.timeouts; missing = c.missing; errors = c.errors;
            interval = c.interval.summary(); decode = c.decode.summary();
            decodedToDraw = c.decodedToDraw.summary(); full = c.full.summary();
        }
    }
}
