package it.antoniogiudice.ktm690dash;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import static it.antoniogiudice.ktm690dash.Telemetry.Metric;

final class ObdSession {
    interface Listener {
        void reading(Metric metric, Double value, String source);
        void status(String label);
        default void frame(LampFrame frame) {}
        default void diagnostic(Metric metric, long startedMs, long decodedMs,
                                ObdDiagnostics.Result result) {}
    }

    private final InputStream input;
    private final OutputStream output;
    private final Listener listener;
    private final ObdTrace trace;
    private final StringBuilder line = new StringBuilder();
    private final long[] pauseUntil = new long[Metric.values().length];
    private boolean canMonitor;
    private boolean gearSeen;
    private boolean canReadStand;
    private final IntSupplier warningLamps;
    private final Supplier<PollIntervals> pollIntervals;
    private long standRetryAt;
    private long lastObdData;
    private long lastZeroSpeed = -1;
    private final SingleReplyTrial rpmTrial = new SingleReplyTrial(0x0C, 2);
    private final SingleReplyTrial speedTrial = new SingleReplyTrial(0x0D, 1);
    private final java.util.concurrent.atomic.AtomicBoolean fastReplyBlocked;

    ObdSession(InputStream input, OutputStream output, Listener listener, ObdTrace trace,
               java.util.concurrent.atomic.AtomicBoolean fastReplyBlocked) {
        this(input, output, listener, trace, fastReplyBlocked, () -> WarningLamps.DEFAULTS);
    }

    ObdSession(InputStream input, OutputStream output, Listener listener, ObdTrace trace,
               java.util.concurrent.atomic.AtomicBoolean fastReplyBlocked, IntSupplier warningLamps) {
        this(input, output, listener, trace, fastReplyBlocked, warningLamps, () -> PollIntervals.DEFAULTS);
    }

    ObdSession(InputStream input, OutputStream output, Listener listener, ObdTrace trace,
               java.util.concurrent.atomic.AtomicBoolean fastReplyBlocked, IntSupplier warningLamps,
               Supplier<PollIntervals> pollIntervals) {
        this.warningLamps = warningLamps;
        this.pollIntervals = pollIntervals;
        this.trace = trace;
        this.fastReplyBlocked = fastReplyBlocked;
        this.input = input;
        this.output = output;
        this.listener = listener;
    }

    void run() throws IOException, InterruptedException {
        // A stray character also exits monitor mode left open by an interrupted connection.
        send("\r");
        readReply(1800);
        requireOk("ATD");
        requireOk("ATE0");
        requireOk("ATL0");
        requireOk("ATH0");
        requireOk("ATSP0");
        listener.status("Ricerca della centralina.");
        String supported = command("0100", 12000);
        if (!supported.toUpperCase(Locale.ROOT).replaceAll("\\s+", "").contains("4100")) {
            throw new IOException("Centralina assente. Controlla il quadro e il cavo a 6 pin.");
        }
        String protocol = command("ATDPN", 1500).trim().toUpperCase(Locale.ROOT);
        canMonitor = protocol.matches("A?[68]");
        canReadStand = canMonitor;
        lastObdData = now();
        listener.status("Dati in diretta");
        if (!canMonitor) listener.reading(Metric.GEAR, null, "CAN KTM non accessibile");

        PollSchedule schedule = new PollSchedule(now());
        while (!Thread.currentThread().isInterrupted()) {
            long cycleStarted = now();
            PollIntervals intervals = pollIntervals.get();
            if (schedule.priorityDue(Metric.RPM, cycleStarted, intervals)) poll(Metric.RPM);
            if (schedule.priorityDue(Metric.SPEED, now(), intervals)) poll(Metric.SPEED);
            long scheduledAt = now();
            int lamps = warningLamps.getAsInt();
            Metric auxiliary = schedule.next(scheduledAt, canMonitor,
                    WarningLamps.enabled(lamps, WarningLamps.SIDESTAND)
                            && canReadStand && scheduledAt >= standRetryAt,
                    WarningLamps.enabled(lamps, WarningLamps.ENGINE), intervals);
            if (auxiliary == Metric.GEAR) monitorGear();
            else if (auxiliary == Metric.SIDESTAND) monitorStand();
            else if (auxiliary != null) poll(auxiliary);
            if (now() - lastObdData > 4500) {
                throw new IOException("La centralina non risponde più.");
            }
            long wait = PollSchedule.MIN_PAIR_MS - (now() - cycleStarted);
            if (wait > 0) Thread.sleep(wait);
        }
    }

    private void poll(Metric metric) throws IOException, InterruptedException {
        if (metric != Metric.VOLTAGE && now() < pauseUntil[metric.ordinal()]) return;
        long started = now();
        Double value = null;
        String source = metric.unit;
        try {
            if (now() >= pauseUntil[metric.ordinal()]) {
                String request = String.format(Locale.ROOT, "01%02X", metric.pid);
                value = readMetric(metric, request);
                if (value != null) {
                    lastObdData = now();
                } else {
                    long retry = metric == Metric.RPM || metric == Metric.SPEED ? 0 : 7000;
                    pauseUntil[metric.ordinal()] = now() + retry;
                }
            }
            if (metric == Metric.VOLTAGE && value == null) {
                value = Telemetry.adapterVoltage(command("ATRV", 1200));
                source = "V · adattatore";
            }
        } catch (ReplyTimeout error) {
            if (tracked(metric)) listener.diagnostic(metric, started, now(), ObdDiagnostics.Result.TIMEOUT);
            throw error;
        } catch (IOException error) {
            if (tracked(metric)) listener.diagnostic(metric, started, now(), ObdDiagnostics.Result.IO_ERROR);
            throw error;
        }
        if (tracked(metric)) listener.diagnostic(metric, started, now(),
                value == null ? ObdDiagnostics.Result.MISSING : ObdDiagnostics.Result.OK);
        if (metric == Metric.SPEED) lastZeroSpeed = value != null && value == 0 ? now() : -1;
        listener.reading(metric, value, value == null ? "Dato non disponibile" : source);
    }

    private static boolean tracked(Metric metric) {
        return metric == Metric.RPM || metric == Metric.SPEED;
    }

    private Double readMetric(Metric metric, String request) throws IOException, InterruptedException {
        SingleReplyTrial trial = metric == Metric.RPM ? rpmTrial
                : metric == Metric.SPEED ? speedTrial : null;
        // Only trial the optional adapter feature on CAN, while a fresh speed sample indicates zero.
        boolean stationary = canMonitor && lastZeroSpeed >= 0 && now() - lastZeroSpeed < 1500;
        if (trial == null || fastReplyBlocked.get() || !stationary)
            return Telemetry.obdValue(metric, command(request, 2000));

        if (trial.useLimited(true)) {
            long start = now();
            String reply;
            try {
                reply = command(request + "1", 2000);
            } catch (IOException error) {
                // A missing prompt makes another command on this socket unsafe. Reconnect normally.
                fastReplyBlocked.set(true);
                trace.event("FAST_REPLY " + metric + " RECONNECT_STANDARD");
                throw error;
            }
            Double value = Telemetry.obdValue(metric, reply);
            if (value != null && trial.isSingle(reply)) {
                String result = trial.trial(now() - start);
                if (result != null) trace.event("FAST_REPLY " + metric + " " + result);
                return value;
            }
            trial.disable();
            trace.event("FAST_REPLY " + metric + " FALLBACK_STANDARD");
            return Telemetry.obdValue(metric, command(request, 2000));
        }

        long start = now();
        String reply = command(request, 2000);
        Double value = Telemetry.obdValue(metric, reply);
        if (trial.shouldRecordBaseline(true)) {
            if (value != null && trial.isSingle(reply)) trial.baseline(now() - start);
            else if (value != null) {
                trial.disable();
                trace.event("FAST_REPLY " + metric + " MULTIPLE_OR_UNEXPECTED_RESPONSES");
            }
        }
        return value;
    }

    private void monitorGear() throws IOException, InterruptedException {
        long started = now();
        CanRead<Integer> result;
        try {
            result = monitorCan("129", row -> {
                LampFrame frame = LampFrame.parse(row);
                if (frame != null) listener.frame(frame);
                return Telemetry.gear(row);
            });
        } catch (ReplyTimeout error) {
            listener.diagnostic(Metric.GEAR, started, now(), ObdDiagnostics.Result.TIMEOUT);
            throw error;
        } catch (IOException error) {
            listener.diagnostic(Metric.GEAR, started, now(), ObdDiagnostics.Result.IO_ERROR);
            throw error;
        }
        listener.diagnostic(Metric.GEAR, started, result.decodedAt > 0 ? result.decodedAt : now(),
                !result.supported ? ObdDiagnostics.Result.MISSING
                        : result.value != null ? ObdDiagnostics.Result.OK
                        : result.timedOut ? ObdDiagnostics.Result.TIMEOUT : ObdDiagnostics.Result.MISSING);
        if (!result.supported) {
            canMonitor = false;
            listener.reading(Metric.GEAR, null, "Adattatore senza monitor o filtro CAN");
        } else if (result.value != null) {
            gearSeen = true;
            listener.reading(Metric.GEAR, result.value.doubleValue(), "Sensore KTM");
        } else if (!gearSeen) {
            listener.reading(Metric.GEAR, null, "Frame CAN non ricevuto");
        }
    }

    private void monitorStand() throws IOException, InterruptedException {
        CanRead<Can540Frame> result = monitorCan("540", Can540Frame::parse);
        if (!result.supported) {
            canReadStand = false;
            listener.reading(Metric.SIDESTAND, null, "Adattatore senza monitor o filtro CAN");
        } else if (result.value == null) {
            // Keep the last reading until its UI expiry and avoid repeated empty monitor windows.
            standRetryAt = now() + 5000;
        } else {
            Boolean down = result.value.standDown();
            listener.reading(Metric.SIDESTAND, down == null ? null : down ? 1.0 : 0.0, "CAN 540");
        }
    }

    private static final class CanRead<T> {
        final boolean supported;
        final T value;

        final long decodedAt;
        final boolean timedOut;

        CanRead(boolean supported, T value, long decodedAt, boolean timedOut) {
            this.supported = supported;
            this.value = value;
            this.decodedAt = decodedAt;
            this.timedOut = timedOut;
        }
    }

    private <T> CanRead<T> monitorCan(String id, Function<String, T> decode)
            throws IOException, InterruptedException {
        if (!ok(command("ATCAF0", 1200)) || !ok(command("ATH1", 1200))
                || !ok(command("ATCRA" + id, 1200))) {
            restoreObd();
            return new CanRead<>(false, null, 0, false);
        }

        send("ATMA\r");
        long until = now() + 240;
        T value = null;
        boolean promptReceived = false;
        boolean unsupported = false;
        boolean timedOut = false;
        long decodedAt = 0;
        while (value == null && !promptReceived) {
            int ch = readByte(until, false);
            if (ch < 0) {
                timedOut = true;
                break;
            }
            if (ch == '>') {
                promptReceived = true;
            } else if (ch == '\r' || ch == '\n') {
                String row = line.toString().trim();
                value = decode.apply(row);
                if (value != null) decodedAt = now();
                unsupported |= row.equals("?");
                line.setLength(0);
            } else if (line.length() < 256) {
                line.append((char) ch);
            }
        }
        line.setLength(0);
        if (!promptReceived) {
            send(" ");
            readReply(1500);
        }
        restoreObd();
        return new CanRead<>(!unsupported, value, decodedAt, timedOut);
    }

    private void restoreObd() throws IOException, InterruptedException {
        if (!ok(command("ATCRA", 1200))) requireOk("ATAR");
        requireOk("ATH0");
        requireOk("ATCAF1");
    }

    private void requireOk(String request) throws IOException, InterruptedException {
        if (!ok(command(request, 1800))) {
            throw new IOException("Comando non supportato dall'adattatore: " + request);
        }
    }

    private static boolean ok(String reply) {
        for (String row : reply.split("[\\r\\n]+")) {
            if (row.trim().equalsIgnoreCase("OK")) return true;
        }
        return false;
    }

    private String command(String request, long millis) throws IOException, InterruptedException {
        send(request + "\r");
        return readReply(millis);
    }

    private void send(String command) throws IOException {
        byte[] sent = command.getBytes(StandardCharsets.US_ASCII);
        trace.tx(sent);
        output.write(sent);
        output.flush();
    }

    private static final class ReplyTimeout extends IOException {
        ReplyTimeout() { super("Nessuna risposta dall'adattatore OBD."); }
    }

    private String readReply(long millis) throws IOException, InterruptedException {
        long until = now() + millis;
        StringBuilder response = new StringBuilder();
        while (true) {
            int ch = readByte(until);
            if (ch == '>') return response.toString();
            if (ch < 0) throw new ReplyTimeout();
            if (response.length() < 16384) response.append((char) ch);
        }
    }

    private int readByte(long until) throws IOException, InterruptedException {
        return readByte(until, true);
    }

    private int readByte(long until, boolean logTimeout) throws IOException, InterruptedException {
        while (now() < until) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (input.available() > 0) {
                int ch = input.read();
                if (ch < 0) throw new IOException("Adattatore scollegato.");
                trace.rx(ch);
                return ch;
            }
            Thread.sleep(4);
        }
        if (logTimeout) trace.event("TIMEOUT");
        else trace.boundary();
        return -1;
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}
