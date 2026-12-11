package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.view.View;

import java.util.Locale;

final class RideChartDialog {
    private static final String[] LABEL = {"Velocità", "Giri motore", "Liquido"};
    private static final String[] UNIT = {" km/h", " rpm", " °C"};
    private static final int[] COLOR = {0xffffad6c, 0xff8ac8ff, 0xff85e2b2};

    static void show(Activity activity, RideChart data, boolean demo) {
        DashPanels panels = new DashPanels(activity);
        LinearLayout body = panels.stack();
        LinearLayout card = panels.card(null);
        panels.addCard(body, card);
        if (data.points.isEmpty()) {
            card.addView(panels.text("Nessuna telemetria salvata per l’ultimo viaggio. Il grafico sarà disponibile dopo un nuovo viaggio registrato con OBD.", 15, DashPanels.MUTED, false));
        } else {
            Plot plot = new Plot(activity, data);
            LinearLayout values = panels.row();
            TextView time = panels.text("", 15, DashPanels.WHITE, true);
            time.setPadding(0, 0, panels.dp(14), 0);
            time.setMinWidth(panels.dp(112));
            values.addView(time);
            TextView[] metric = new TextView[3];
            for (int i = 0; i < metric.length; i++) {
                metric[i] = panels.text("", 12, COLOR[i], true);
                values.addView(metric[i], new LinearLayout.LayoutParams(0, -2, 1));
            }
            card.addView(values);
            card.addView(plot, new LinearLayout.LayoutParams(-1,panels.dp(123)));
            SeekBar cursor = new SeekBar(activity);
            cursor.setMax(1000);
            cursor.setContentDescription("Scorri la linea del tempo del viaggio");
            card.addView(cursor, new LinearLayout.LayoutParams(-1, panels.dp(42)));
            Runnable update = () -> {
                long t = plot.start + Math.round((plot.end - plot.start) * (cursor.getProgress() / 1000.0));
                RideChart.Distance distance = data.distanceAt(t);
                String distanceLabel = distance == null ? "— km" : String.format(Locale.ITALY,
                        "%s%.1f km", distance.partial ? "≥ " : "",
                        distance.partial ? Math.floor(distance.km * 10) / 10 : distance.km);
                time.setText(time(t) + "\n" + distanceLabel);
                RideChart.Point p = data.nearest(t);
                for (int i = 0; i < metric.length; i++) {
                    Double value = p == null ? null : p.value(i);
                    metric[i].setText(LABEL[i] + "\n" + (value == null ? "—" : Math.round(value) + UNIT[i]));
                }
                plot.cursor = t;
                plot.invalidate();
            };
            cursor.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) { update.run(); }
                @Override public void onStartTrackingTouch(SeekBar bar) {}
                @Override public void onStopTrackingTouch(SeekBar bar) {}
            });
            update.run();
            String kept = plot.start > 0 ? " · Mostra la parte più recente" : "";
            TextView note = panels.text("Tempo viaggio " + time(plot.start) + " – " + time(plot.last) + kept
                    + "\nKm dalla partenza. ≥ indica un minimo registrato; — indica un dato assente. Scale separate.", 11, DashPanels.MUTED, false);
            card.addView(note);
        }
        panels.open("Grafico ultimo viaggio", demo ? "Dati simulati · Nessuna connessione OBD necessaria" :
                "Dati OBD salvati sul dispositivo", body, null, null);
    }

    private static String time(long millis) {
        long seconds = millis / 1000;
        if (seconds >= 3600) return String.format(Locale.ITALY, "%d:%02d:%02d", seconds/3600, seconds/60%60, seconds%60);
        return String.format(Locale.ITALY, "%02d:%02d", seconds/60, seconds%60);
    }

    private static final class Plot extends View {
        private final RideChart data;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path[] traces = {new Path(), new Path(), new Path()};
        private final Path[] dots = {new Path(), new Path(), new Path()};
        private final double[] minimum = {0, 0, 0};
        private final double[] maximum = {120, TachoScale.MAX_RPM, 120};
        private final float density;
        final long start, end, last;
        long cursor;
        Plot(Context context, RideChart data) {
            super(context);
            this.data = data;
            density = context.getResources().getDisplayMetrics().density;
            start = data.points.get(0).ms;
            last = data.points.get(data.points.size() - 1).ms;
            end = Math.max(start + 1, last);
            for (RideChart.Point p : data.points) {
                for (int i = 0; i < maximum.length; i++) {
                    Double value = p.value(i);
                    if (value != null) {
                        minimum[i] = Math.min(minimum[i], value);
                        maximum[i] = Math.max(maximum[i], value);
                    }
                }
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            for (int i = 0; i < traces.length; i++) {
                traces[i].rewind();
                dots[i].rewind();
                RideChart.Point previous = null;
                boolean previousConnected = false;
                for (RideChart.Point p : data.points) {
                    Double value = p.value(i);
                    boolean connected = RideChart.connects(previous, p, i);
                    if (!connected && previous != null && previous.value(i) != null && !previousConnected)
                        dots[i].addCircle(x(previous.ms), y(i, previous.value(i)), density * 1.8f, Path.Direction.CW);
                    if (value != null) {
                        if (connected) traces[i].lineTo(x(p.ms), y(i, value));
                        else traces[i].moveTo(x(p.ms), y(i, value));
                    }
                    previous = p;
                    previousConnected = connected;
                }
                if (previous != null && previous.value(i) != null && !previousConnected)
                    dots[i].addCircle(x(previous.ms), y(i, previous.value(i)), density * 1.8f, Path.Direction.CW);
            }
        }

        private float x(long time) {
            return 5 * density + (getWidth() - 10 * density) * (float) ((time - start) / (double) (end - start));
        }

        private float y(int metric, double value) {
            return getHeight() - 7 * density - (getHeight() - 14 * density)
                    * (float) ((value - minimum[metric]) / (maximum[metric] - minimum[metric]));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(density);
            paint.setColor(DashPanels.DIVIDER);
            for (int i = 0; i <= 4; i++) {
                float y = 7 * density + (getHeight() - 14 * density) * i / 4f;
                canvas.drawLine(5 * density, y, getWidth() - 5 * density, y, paint);
            }
            paint.setStrokeWidth(1.7f * density);
            for (int i = 0; i < traces.length; i++) {
                paint.setColor(COLOR[i]);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawPath(traces[i], paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawPath(dots[i], paint);
            }
            paint.setColor(DashPanels.WHITE);
            paint.setStrokeWidth(density);
            canvas.drawLine(x(cursor), 2 * density, x(cursor), getHeight() - 2 * density, paint);
        }
    }
}
