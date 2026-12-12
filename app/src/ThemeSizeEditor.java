package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

final class ThemeSizeEditor {
    interface Save { void apply(int[] sizes, Runnable done); }

    static void show(Activity activity, ThemeProfile base, int[] day, int[] night, boolean nightMode,
                     Save save, Runnable back) {
        DashPanels panels = new DashPanels(activity);
        int[] draft = base.typeSizes();
        int[] selected = {DashType.GEAR.ordinal()};
        boolean[] dark = {nightMode};
        LinearLayout box = panels.stack();
        box.setPadding(panels.dp(16), panels.dp(4), panels.dp(16), panels.dp(10));
        DashboardView preview = new DashboardView(activity, true, () -> {}, () -> {});
        preview.setProportionalPreview();
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        preview.update(5250.0, 36.0, "100", "4", 87.0, "14.2", false,
                22.0, false, false, false, WarningLamps.DEFAULTS, "38,6", false, "17:28", 1);

        LinearLayout controls = panels.row();
        Spinner fields = new Spinner(activity);
        fields.setContentDescription("Elemento del cruscotto");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item,
                java.util.Arrays.stream(DashType.values()).map(v -> v.label).toArray(String[]::new));
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        fields.setAdapter(adapter);
        fields.setSelection(selected[0]);
        controls.addView(fields, new LinearLayout.LayoutParams(0, panels.dp(48), 1f));
        TextView minus = panels.button("\u2212", false, () -> {});
        minus.setContentDescription("Riduci dimensione");
        TextView plus = panels.button("+", false, () -> {});
        plus.setContentDescription("Aumenta dimensione");
        TextView value = panels.text("", 14, DashPanels.WHITE, false);
        value.setGravity(Gravity.CENTER);
        controls.addView(minus, new LinearLayout.LayoutParams(panels.dp(48), panels.dp(48)));
        controls.addView(value, new LinearLayout.LayoutParams(panels.dp(56), panels.dp(48)));
        controls.addView(plus, new LinearLayout.LayoutParams(panels.dp(48), panels.dp(48)));
        LinearLayout settings = panels.card("REGOLAZIONI");
        settings.addView(controls);

        TextView palette = panels.button("", false, () -> {});
        settings.addView(palette);
        LinearLayout sample = panels.card("ANTEPRIMA");
        sample.addView(preview, new LinearLayout.LayoutParams(-1, panels.dp(160)));
        box.addView(panels.columns(settings, sample));
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(box);
        Runnable refresh = () -> {
            int f = draft[selected[0]];
            value.setText(f + "%");
            minus.setEnabled(f > DashType.MIN);
            plus.setEnabled(f < DashType.MAX);
            palette.setText(dark[0] ? "Anteprima: Notte" : "Anteprima: Giorno");
            preview.transitionTheme(base.withTypeSizes(draft).preview(dark[0] ? night : day), dark[0], false);
        };
        minus.setOnClickListener(v -> {
            int i = selected[0];
            draft[i] = Math.max(DashType.MIN, draft[i] - DashType.STEP);
            refresh.run();
        });
        plus.setOnClickListener(v -> {
            int i = selected[0];
            draft[i] = Math.min(DashType.MAX, draft[i] + DashType.STEP);
            refresh.run();
        });
        palette.setOnClickListener(v -> { dark[0] = !dark[0]; refresh.run(); });
        fields.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) {}
            @Override public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                selected[0] = position;
                refresh.run();
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Dimensione caratteri")
                .setView(scroll).setNegativeButton("Annulla", (d, w) -> back.run())
                .setNeutralButton("Predefinito", null)
                .setPositiveButton(base.builtIn() ? "Salva copia" : "Salva", null).create();
        dialog.setOnCancelListener(d -> back.run());
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                draft[selected[0]] = DashType.DEFAULT;
                refresh.run();
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (java.util.Arrays.equals(draft, base.typeSizes())) { dialog.dismiss(); back.run(); }
                else save.apply(draft.clone(), dialog::dismiss);
            });
        });
        refresh.run();
        dialog.show();
        if (panels.wide() && dialog.getWindow() != null) {
            int screen = activity.getResources().getDisplayMetrics().widthPixels;
            dialog.getWindow().setLayout(Math.min(screen - panels.dp(32), panels.dp(820)), -2);
        }
    }
}
