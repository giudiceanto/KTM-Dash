package it.antoniogiudice.ktm690dash;

import static it.antoniogiudice.ktm690dash.Telemetry.Metric;
import static it.antoniogiudice.ktm690dash.ObdDiagnostics.Result;

public final class ObdDiagnosticsTest {
    public static void main(String[] args) {
        ObdDiagnostics d = new ObdDiagnostics();
        d.completed(Metric.GEAR, 100, 140, Result.OK);
        d.applied(Metric.GEAR, true, 141);
        d.frameDrawn(160);
        d.frameDrawn(170);
        d.completed(Metric.GEAR, 1200, 1300, Result.TIMEOUT);
        d.completed(Metric.GEAR, 1500, 1520, Result.MISSING);
        d.completed(Metric.GEAR, 1550, 1560, Result.IO_ERROR);
        d.completed(Metric.GEAR, 2000, 2050, Result.OK);
        d.applied(Metric.GEAR, true, 1999);
        d.frameDrawn(2090);
        ObdDiagnostics.Row r = d.snapshot()[0];
        expect(r.received, 2); expect(r.timeouts, 1); expect(r.missing, 1); expect(r.errors, 1);
        expect(r.interval[0], 1910); expect(r.decode[0], 45); expect(r.decode[1], 50);
        expect(r.decodedToDraw[0], 20); expect(r.full[0], 60);
        d.connectionBoundary();
        d.completed(Metric.GEAR, 10000, 10100, Result.OK);
        expect(d.snapshot()[0].interval[0], 1910);
        expect(d.snapshot()[1].received, 0);
        expect(d.snapshot()[1].decode[0], -1);
        d.reset();
        expect(d.snapshot()[0].received, 0);
        expect(d.snapshot()[0].full[0], -1);
        System.out.println("PASS: passive OBD diagnostic timings, failures, boundaries and reset");
    }

    private static void expect(long got, long expected) {
        if (got != expected) throw new AssertionError(got + " != " + expected);
    }
}
