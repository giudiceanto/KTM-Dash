package it.antoniogiudice.ktm690dash;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class AppShortcuts extends HorizontalScrollView {
    private static final String PINS = "pinned_packages";
    private static final String OSMAND = "net.osmand";
    private static final int ACCENT = 0xffff6600;

    private final int size;
    private final int gap;
    private int foreground;
    private final Supplier<Drawable> background;
    private final Consumer<Intent> launch;
    private final SharedPreferences preferences;
    private final LinearLayout row;
    private boolean removing;
    private ComponentName settingsFallback;
    private View dragged;
    private View dropTarget;
    private boolean reordered;
    private float dragX;
    private final Runnable scrollDrag = this::scrollDragFrame;

    AppShortcuts(Context context, int size, int gap, Supplier<Drawable> background, int foreground,
                 Consumer<Intent> launch) {
        super(context);
        this.size = size;
        this.gap = gap;
        this.background = background;
        this.foreground = foreground;
        this.launch = launch;
        preferences = context.getSharedPreferences("app_shortcuts", Context.MODE_PRIVATE);
        row = new LinearLayout(context);
        setHorizontalScrollBarEnabled(false);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        refresh();
    }

    void recolor(int foreground) {
        this.foreground = foreground;
        for (int i = 0; i < row.getChildCount(); i++) {
            View tile = row.getChildAt(i);
            tile.setBackground(background.get());
            // Only our Add/Cancel icon is monochrome. Pinned apps use their Android icons.
            if (tile.getTag() == null && tile instanceof ImageButton)
                ((ImageButton) tile).setColorFilter(removing ? ACCENT : foreground);
        }
    }

    void refresh() {
        refresh(false);
    }

    private void refresh(boolean showEnd) {
        endDrag();
        int previousScroll = getScrollX();
        Map<String, ResolveInfo> available = availableApps();
        PackageManager packages = getContext().getPackageManager();
        row.removeAllViews();
        for (String packageName : pinned()) {
            ResolveInfo app = available.get(packageName);
            if (app == null) continue;
            String label = app.loadLabel(packages).toString();
            ImageButton button = control(removing ? "Rimuovi scorciatoia di " + label : label);
            button.setImageDrawable(app.loadIcon(packages));
            int padding = size / 6;
            button.setPadding(padding, padding, padding, padding);
            button.setTag(packageName);
            if (removing) {
                button.setForegroundGravity(Gravity.TOP | Gravity.END);
                button.setForeground(getContext().getDrawable(R.drawable.ic_remove_badge));
                button.setOnClickListener(view -> removeShortcut(packageName));
            } else {
                button.setOnClickListener(view -> open(app));
                button.setOnLongClickListener(this::beginDrag);
            }
            addControl(button);
        }
        if (row.getChildCount() == 0) removing = false;
        ImageButton add = control(removing ? "Annulla rimozione" : "Aggiungi scorciatoia");
        add.setImageResource(removing ? R.drawable.ic_cancel : R.drawable.ic_add);
        add.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        add.setColorFilter(removing ? ACCENT : foreground);
        add.setOnClickListener(view -> {
            if (removing) setRemovalMode(false);
            else chooseApp();
        });
        add.setOnLongClickListener(view -> {
            setRemovalMode(!removing);
            return true;
        });
        addControl(add);
        post(() -> {
            if (showEnd) scrollTo(Math.max(0, row.getWidth() - getWidth()), 0);
            else scrollTo(previousScroll, 0);
        });
    }

    private boolean beginDrag(View button) {
        if (row.getChildCount() < 3 || dragged != null) return true;
        dragged = button;
        if (button.startDragAndDrop(null, new DragShadowBuilder(button), button, 0)) {
            button.setAlpha(0.35f);
        } else {
            endDrag();
        }
        return true;
    }

    @Override public boolean onDragEvent(DragEvent event) {
        if (dragged == null || event.getLocalState() != dragged) return super.onDragEvent(event);
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
            case DragEvent.ACTION_DRAG_ENTERED:
                return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                dragX = event.getX();
                setDropTarget(targetAt(dragX));
                removeCallbacks(scrollDrag);
                if (scrollDirection() != 0) postOnAnimation(scrollDrag);
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                removeCallbacks(scrollDrag);
                setDropTarget(null);
                return true;
            case DragEvent.ACTION_DROP:
                removeCallbacks(scrollDrag);
                reordered = moveShortcut((String) dragged.getTag(), (String) targetAt(event.getX()).getTag());
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                boolean changed = reordered;
                endDrag();
                if (changed) refresh();
                return true;
            default:
                return false;
        }
    }

    private View targetAt(float x) {
        float rowX = x + getScrollX() - row.getLeft();
        View nearest = dragged;
        float bestDistance = Float.MAX_VALUE;
        for (int index = 0; index < row.getChildCount() - 1; index++) {
            View child = row.getChildAt(index);
            float distance = Math.abs(rowX - (child.getLeft() + child.getWidth() / 2f));
            if (distance < bestDistance) {
                bestDistance = distance;
                nearest = child;
            }
        }
        return nearest;
    }

    private void setDropTarget(View target) {
        if (target == dragged) target = null;
        if (dropTarget == target) return;
        if (dropTarget != null) dropTarget.setForeground(null);
        dropTarget = target;
        if (target != null) {
            GradientDrawable border = new GradientDrawable();
            border.setColor(android.graphics.Color.TRANSPARENT);
            border.setCornerRadius(size / 7f);
            border.setStroke(Math.max(2, gap / 2), ACCENT);
            target.setForeground(border);
        }
    }

    private int scrollDirection() {
        int edge = Math.min(size / 2, getWidth() / 4);
        if (dragX < edge && canScrollHorizontally(-1)) return -1;
        if (dragX > getWidth() - edge && canScrollHorizontally(1)) return 1;
        return 0;
    }

    private void scrollDragFrame() {
        int direction = scrollDirection();
        if (dragged == null || direction == 0) return;
        scrollBy(direction * Math.max(1, size / 10), 0);
        setDropTarget(targetAt(dragX));
        postOnAnimation(scrollDrag);
    }

    private boolean moveShortcut(String source, String target) {
        List<String> pins = pinned();
        int from = pins.indexOf(source);
        int to = pins.indexOf(target);
        if (from < 0 || to < 0 || from == to) return false;
        pins.remove(from);
        pins.add(to, source);
        save(pins);
        return true;
    }

    private void endDrag() {
        removeCallbacks(scrollDrag);
        setDropTarget(null);
        if (dragged != null) dragged.setAlpha(1f);
        dragged = null;
        reordered = false;
    }

    @Override protected void onDetachedFromWindow() {
        endDrag();
        super.onDetachedFromWindow();
    }

    private void setRemovalMode(boolean enabled) {
        if (enabled && row.getChildCount() <= 1) return;
        removing = enabled;
        refresh();
        if (enabled) announceForAccessibility("Seleziona la scorciatoia da rimuovere");
    }

    private void removeShortcut(String packageName) {
        List<String> pins = pinned();
        if (pins.remove(packageName)) save(pins);
        setRemovalMode(false);
    }

    private ImageButton control(String label) {
        ImageButton button = new ImageButton(getContext());
        button.setContentDescription(label);
        button.setTooltipText(label);
        button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        button.setBackground(background.get());
        return button;
    }

    private void addControl(View button) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
        if (row.getChildCount() > 0) params.leftMargin = gap;
        row.addView(button, params);
    }

    private Map<String, ResolveInfo> availableApps() {
        Context context = getContext();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, ResolveInfo> available = new LinkedHashMap<>();
        for (ResolveInfo app : context.getPackageManager().queryIntentActivities(launcher, 0)) {
            if (!app.activityInfo.exported || context.getPackageName().equals(app.activityInfo.packageName)) continue;
            available.putIfAbsent(app.activityInfo.packageName, app);
        }
        settingsFallback = null;
        ResolveInfo settings = context.getPackageManager().resolveActivity(new Intent(Settings.ACTION_SETTINGS), 0);
        if (settings != null && settings.activityInfo != null && settings.activityInfo.exported
                && !available.containsKey(settings.activityInfo.packageName)) {
            available.put(settings.activityInfo.packageName, settings);
            settingsFallback = new ComponentName(settings.activityInfo.packageName, settings.activityInfo.name);
        }
        return available;
    }

    private List<String> pinned() {
        List<String> pins = new ArrayList<>();
        String saved = preferences.getString(PINS, OSMAND);
        for (String packageName : saved.split(",")) {
            if (!packageName.isEmpty()) pins.add(packageName);
        }
        return pins;
    }

    private void save(List<String> pins) {
        preferences.edit().putString(PINS, String.join(",", pins)).apply();
    }

    private void chooseApp() {
        Context context = getContext();
        PackageManager packages = context.getPackageManager();
        Map<String, ResolveInfo> available = availableApps();
        List<String> pins = pinned();
        available.keySet().removeAll(pins);
        List<ResolveInfo> choices = new ArrayList<>(available.values());
        Collator collator = Collator.getInstance();
        choices.sort((first, second) -> collator.compare(first.loadLabel(packages), second.loadLabel(packages)));
        if (choices.isEmpty()) {
            new AlertDialog.Builder(context).setMessage("Nessun’altra app disponibile.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (ResolveInfo choice : choices) labels.add(choice.loadLabel(packages).toString());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, labels);
        new AlertDialog.Builder(context)
                .setTitle("Aggiungi scorciatoia")
                .setAdapter(adapter, (dialog, index) -> {
                    pins.add(choices.get(index).activityInfo.packageName);
                    save(pins);
                    refresh(true);
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void open(ResolveInfo app) {
        ComponentName component = new ComponentName(app.activityInfo.packageName, app.activityInfo.name);
        launch.accept(component.equals(settingsFallback)
                ? new Intent(Settings.ACTION_SETTINGS).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                : Intent.makeMainActivity(component));
    }
}
