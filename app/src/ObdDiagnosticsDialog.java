package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

final class ObdDiagnosticsDialog {
    private ObdDiagnosticsDialog() {}

    static void show(Activity activity, ObdDiagnostics live, boolean demo) {
        DashPanels panels = new DashPanels(activity);
        LinearLayout body = panels.stack();
        TextView[] data = new TextView[ObdDiagnostics.METRICS.length];
        LinearLayout left = panels.stack(), right = panels.stack();
        for (int i = 0; i < data.length; i++) {
            LinearLayout card = panels.card(ObdDiagnostics.METRICS[i].label);
            data[i] = panels.text("", 14, DashPanels.WHITE, false);
            card.addView(data[i]);
            panels.addCard(i < 2 ? left : right, card);
        }
        LinearLayout legend = panels.card("Come leggere i tempi");
        legend.addView(panels.text("Mediana / 95° percentile sulle ultime 120 misure per voce. "
                + "L'intervallo conta solo dati decodificati; i tempi a schermo contano solo i campioni disegnati. "
                + "Un dato mancante non equivale a un timeout.", 12, DashPanels.MUTED, false));
        panels.addCard(right, legend);
        body.addView(panels.columns(left, right));
        ObdDiagnostics source = demo ? new ObdDiagnostics() : live;
        Handler handler = new Handler(Looper.getMainLooper());
        AlertDialog dialog = panels.open("Diagnostica OBD",
                demo ? "Dati simulati · Nessun adattatore richiesto"
                        : "Da usare a moto ferma · Nessuna richiesta aggiuntiva",
                body, "Azzera", source::reset);
        Runnable pulse = new Runnable() {
            final long base = ObdDiagnostics.now();
            final long[] next = {base, base, base};
            final long[] count = new long[next.length];

            @Override public void run() {
                if (!dialog.isShowing()) return;
                if (demo) {
                    long now = ObdDiagnostics.now();
                    for (int i = 0; i < next.length; i++) {
                        if (next[i] > now) continue;
                        long n = count[i]++;
                        long waited = 34 + (n * 17 + 22 * i) % 80;
                        long decoded = now - 28 - (n * 3) % 18;
                        ObdDiagnostics.Result result = n % 17 == 16 && i == 0
                                ? ObdDiagnostics.Result.TIMEOUT : ObdDiagnostics.Result.OK;
                        source.completed(ObdDiagnostics.METRICS[i], decoded - waited, decoded, result);
                        if (result == ObdDiagnostics.Result.OK)
                            source.applied(ObdDiagnostics.METRICS[i], true, decoded);
                        next[i] = now + (i == 0 ? 1250 : 510) + (n * 11) % 90;
                    }
                    source.frameDrawn(now);
                }
                ObdDiagnostics.Row[] rows = source.snapshot();
                for (int i = 0; i < rows.length; i++) {
                    ObdDiagnostics.Row r = rows[i];
                    data[i].setText("Intervallo reale  " + pair(r.interval)
                            + "\nLettura → dato  " + pair(r.decode)
                            + "\nDato → schermo  " + pair(r.decodedToDraw)
                            + "\nLettura → schermo  " + pair(r.full)
                            + "\nValidi " + r.received + "   Timeout " + r.timeouts
                            + "\nMancanti " + r.missing + "   Errori " + r.errors);
                }
                handler.postDelayed(this, 250);
            }
        };
        dialog.setOnDismissListener(d -> handler.removeCallbacks(pulse));
        pulse.run();
    }

    private static String pair(long[] value) {
        return value[0] < 0 ? "—" : String.format(Locale.ITALY, "%d / %d ms", value[0], value[1]);
    }
}
