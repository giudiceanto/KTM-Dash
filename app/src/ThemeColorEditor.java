package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

/** Edits a private draft; the actual dashboard only changes after a successful save. */
final class ThemeColorEditor {
    private static final String[] LABELS = {"Sfondo", "Pannelli (alto)", "Pannelli (basso)",
            "Contagiri e km/h", "Cifra della marcia", "Tasselli spenti", "Cifre della velocit\u00e0",
            "Valori: temperatura, batteria e orario"};

    interface Save { String apply(String name, int[] palette, Runnable done); }

    static void show(Activity activity, ThemeProfile base, Save save) {
        new ThemeColorEditor(activity, base, base.palette(), base.palette(), null, save, null).open();
    }

    static void showVariant(Activity activity, ThemeProfile base, int[] initial, int[] defaults,
                            String title, Save save, Runnable back) {
        new ThemeColorEditor(activity, base, initial, defaults, title, save, back).open();
    }

    private final String title;
    private final int[] defaults;
    private final Runnable back;
    private final Activity activity;
    private final DashPanels style;
    private final ThemeProfile base;
    private final Save save;
    private final DashboardView preview;
    private final EditText hex, name;
    private final SeekBar hue;
    private final Plane plane;
    private final TextView explanation;
    private int[] draft;
    private int selected;
    private boolean syncing, validHex = true, previewQueued;
    private AlertDialog dialog;
    private final float[] hsv = new float[3];

    private ThemeColorEditor(Activity activity, ThemeProfile base, int[] initial, int[] defaults,
                             String title, Save save, Runnable back) {
        this.title = title;
        this.defaults = defaults.clone();
        this.back = back;
        this.activity = activity;
        style = new DashPanels(activity);
        this.base = base;
        this.save = save;
        draft = initial.clone();
        preview = new DashboardView(activity, true, () -> {}, () -> {});
        preview.setFocusable(false);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        preview.update(5250.0, 36.0, "100", "4", 87.0, "14.2", false,
                22.0, false, false, false, WarningLamps.DEFAULTS, "38,6", false, "17:28", 1);
        hex = new EditText(activity);
        hex.setHint("#RRGGBB");
        hex.setContentDescription("Colore HEX #RRGGBB");
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hex.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        hex.setFilters(new InputFilter[] { new InputFilter.LengthFilter(7) });
        name = new EditText(activity);
        name.setHint("Nome del nuovo tema");
        name.setContentDescription("Nome del nuovo tema");
        name.setSingleLine(true);
        name.setFilters(new InputFilter[] { new InputFilter.LengthFilter(32) });
        hue = new SeekBar(activity);
        hue.setMax(359);
        hue.setContentDescription("Tonalit\u00e0");
        plane = new Plane(activity);
        plane.setContentDescription("Tocca per scegliere saturazione e luminosit\u00e0; in alternativa digita il valore HEX");
        explanation = style.text("", 13, DashPanels.MUTED, false);
    }

    private void open() {
        LinearLayout controls = style.card("COLORE");
        Spinner field = new Spinner(activity);
        field.setContentDescription("Elemento da colorare");
        ArrayAdapter<String> list = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, LABELS);
        list.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        field.setAdapter(list);
        controls.addView(field, new LinearLayout.LayoutParams(-1, style.dp(42)));
        controls.addView(plane, new LinearLayout.LayoutParams(-1, style.dp(95)));
        controls.addView(hue, new LinearLayout.LayoutParams(-1, style.dp(36)));
        controls.addView(hex);
        LinearLayout sample = style.card("ANTEPRIMA \u00b7 DATI SIMULATI");
        sample.addView(preview, new LinearLayout.LayoutParams(-1, style.dp(115)));
        sample.addView(explanation);
        if (title == null) sample.addView(name);
        LinearLayout box = style.stack();
        box.setPadding(style.dp(12), style.dp(5), style.dp(12), style.dp(5));
        LinearLayout left = style.stack(), right = style.stack();
        left.addView(controls); right.addView(sample);
        box.addView(style.columns(left, right));
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.addView(box);
        TextView heading = style.text(title == null ? "Personalizza colori" : title, 20, DashPanels.WHITE, true);
        heading.setPadding(style.dp(22), style.dp(14), style.dp(16), style.dp(8));
        dialog = new AlertDialog.Builder(activity).setCustomTitle(heading)
                .setView(scroll).setNeutralButton("Predefinito", null)
                .setNegativeButton("Annulla", (d, w) -> { if (back != null) back.run(); })
                .setPositiveButton(title == null ? "Salva tema" : "Salva palette", null)
                .create();
        if (back != null) dialog.setOnCancelListener(d -> back.run());
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                draft = defaults.clone();
                syncField();
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (!validHex) return;
                String entered = name.getText().toString().trim();
                if (title == null && entered.isEmpty()) { name.setError("Inserisci un nome."); return; }
                String problem = save.apply(entered, draft.clone(), dialog::dismiss);
                if (problem != null) {
                    if (title == null) name.setError(problem);
                    else android.widget.Toast.makeText(activity, problem, android.widget.Toast.LENGTH_LONG).show();
                }
            });
            syncField();
        });
        field.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) {}
            @Override public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                selected = position;
                syncField();
            }
        });
        hue.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!syncing && fromUser) {
                    hsv[0] = value;
                    fromPicker();
                }
            }
        });
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (syncing) return;
                validHex = s.toString().matches("#?[0-9A-Fa-f]{6}");
                if (validHex) {
                    String value = s.toString();
                    draft[selected] = Color.parseColor(value.startsWith("#") ? value : "#" + value);
                    Color.colorToHSV(draft[selected], hsv);
                    hue.setProgress((int) hsv[0]);
                }
                refresh();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        box.setFocusableInTouchMode(true);
        box.requestFocus();
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            View decor = dialog.getWindow().getDecorView();
            View buttons = (View) dialog.getButton(AlertDialog.BUTTON_POSITIVE).getParent();
            scroll.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                android.view.WindowInsets insets = decor.getRootWindowInsets();
                boolean editing = (hex.hasFocus() || name.hasFocus()) && insets != null
                        && insets.isVisible(android.view.WindowInsets.Type.ime());
                int visibility = editing ? View.GONE : View.VISIBLE;
                if (heading.getVisibility() == visibility) return;
                heading.setVisibility(visibility);
                buttons.setVisibility(visibility);
                if (editing) scroll.post(() -> {
                    EditText focused = hex.hasFocus() ? hex : name;
                    focused.requestRectangleOnScreen(new android.graphics.Rect(0, 0,
                            focused.getWidth(), focused.getHeight()), true);
                });
            });
        }
    }

    private void syncField() {
        Color.colorToHSV(draft[selected], hsv);
        hue.setProgress((int) hsv[0]);
        syncHex();
    }

    private void fromPicker() {
        draft[selected] = Color.HSVToColor(hsv);
        syncHex();
    }

    private void syncHex() {
        syncing = true;
        hex.setText(ThemeProfile.hex(draft[selected]));
        validHex = true;
        syncing = false;
        refresh();
    }

    private void refresh() {
        plane.invalidate();
        if (!previewQueued) {
            previewQueued = true;
            preview.postOnAnimation(() -> {
                previewQueued = false;
                preview.setThemeProfile(base.preview(draft));
            });
        }
        boolean readable = ThemeProfile.readablePalette(draft, base.classic);
        explanation.setText(!validHex ? "Inserisci un HEX valido nel formato #RRGGBB."
                : readable ? (title == null ? "Contrasto verificato. Il tema originale non verr\u00e0 modificato." : "Contrasto verificato.")
                : "Contrasto basso (sotto 4,5:1): alcuni dati potrebbero essere poco leggibili. Puoi salvare comunque.");
        explanation.setTextColor(validHex && readable ? DashPanels.MUTED : 0xffffb089);
        if (dialog != null && dialog.isShowing())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(validHex);
    }

    private final class Plane extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint point = new Paint(Paint.ANTI_ALIAS_FLAG);
        Plane(Activity context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            int pure = Color.HSVToColor(new float[] {hsv[0], 1, 1});
            brush.setShader(new LinearGradient(0, 0, w, 0, Color.WHITE, pure, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, brush);
            brush.setShader(new LinearGradient(0, 0, 0, h, 0x00000000, Color.BLACK, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, brush);
            brush.setShader(null);
            float r = style.dp(5);
            float x = Math.max(r, Math.min(w-r, hsv[1]*w));
            float y = Math.max(r, Math.min(h-r, (1-hsv[2])*h));
            point.setStyle(Paint.Style.STROKE);
            point.setStrokeWidth(style.dp(3));
            point.setColor(Color.BLACK);
            canvas.drawCircle(x,y,r,point);
            point.setStrokeWidth(style.dp(1));
            point.setColor(Color.WHITE);
            canvas.drawCircle(x,y,r,point);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                hsv[1] = Math.max(0, Math.min(1, event.getX() / Math.max(1,getWidth())));
                hsv[2] = 1 - Math.max(0, Math.min(1, event.getY() / Math.max(1,getHeight())));
                fromPicker();
                if (action == MotionEvent.ACTION_UP) performClick();
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        @Override public boolean performClick() { super.performClick(); return true; }
    }
}
