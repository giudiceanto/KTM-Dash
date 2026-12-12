package it.antoniogiudice.ktm690dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

import java.util.function.Consumer;
import android.widget.Button;
import android.widget.FrameLayout;

final class DashboardView extends FrameLayout {
    private static final int BACKGROUND = 0xff13171b;
    private static final int SURFACE = 0xff1b2025;
    private static final int TRACK = 0xff343e47;
    private static final int MUTED = 0xffaab8c4;
    private static final int WHITE = 0xfff2f6f8;
    private static final int AMBER = 0xffffb45f;
    private static final int ORANGE = 0xffff6600;
    private static final int GREEN = 0xffa4eb98;
    private static final int RED = 0xffff685d;
    private static final int BLUE = 0xff7cd9f1;
    private static final int YELLOW = 0xffffd047;
    private static final int OFF = 0xff69747e;
    private final Typeface unitFont;
    private final Typeface numberFont;
    private final Typeface labelFont;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final boolean landscape;
    private final float width;
    private final float height;
    private final float dialY;
    private final float tachometerPixels;
    private final Button tripButton;
    private final Runnable resetTrip;
    private View.OnTouchListener retroTripListener;
    private Consumer<Boolean> onRetroChanged;
    private String retroTripFlash;
    private long retroTripFlashUntil;
    private Retro7Dial retroDial;
    private final HoldEffect tripHold = new HoldEffect(this);
    private final android.graphics.Rect gearInk = new android.graphics.Rect();
    private final android.graphics.Rect speedInk = new android.graphics.Rect();
    private final GearMotion gearMotion = new GearMotion();
    private final Drawable coolantIcon, batteryIcon, airIcon, engineIcon, fuelIcon, standIcon;
    private Double rpm;
    private final RpmBarMotion rpmBar = new RpmBarMotion();
    private Double throttle;
    private String speed = "-";
    private String gear = "-";
    private Double coolant;
    private String voltage = "-";
    private Double intake;
    private Boolean mil, stand, reserve;
    private int warningLamps = WarningLamps.DEFAULTS;
    private String trip = "0,0";
    private int tripNumber = 1;
    private String clock = "";
    private boolean adapterVoltage, exactTripZero;
    private ThemeProfile theme;
    private ThemeTachometer themedTacho;
    private LinearGradient themedHeaderFill, themedGearFill;
    private float themedSpeedSize;

    DashboardView(Context context, boolean landscape, Runnable switchTrip, Runnable resetTrip) {
        super(context);
        this.landscape = landscape;
        this.resetTrip = resetTrip;
        numberFont = getResources().getFont(R.font.oxanium_extrabold);
        labelFont = getResources().getFont(R.font.chakra_petch_semibold);
        unitFont = getResources().getFont(R.font.chakra_petch_medium);
        width = landscape ? 880 : 440;
        height = landscape ? 360 : 485;
        dialY = landscape ? 81 : 189;
        tachometerPixels = 5 * getResources().getDisplayMetrics().ydpi / 25.4f;
        coolantIcon = context.getDrawable(R.drawable.ic_dash_coolant).mutate();
        batteryIcon = context.getDrawable(R.drawable.ic_dash_battery).mutate();
        airIcon = context.getDrawable(R.drawable.ic_dash_air).mutate();
        engineIcon = context.getDrawable(R.drawable.ic_dash_engine).mutate();
        fuelIcon = context.getDrawable(R.drawable.ic_dash_fuel).mutate();
        standIcon = context.getDrawable(R.drawable.ic_dash_stand).mutate();
        setWillNotDraw(false);
        tripButton = new Button(context);
        tripButton.setBackground(null);
        tripButton.setPadding(0, 0, 0, 0);
        tripButton.setOnClickListener(view -> switchTrip.run());
        HoldAction.attach(tripButton, resetTrip, tripHold);
        addView(tripButton, new LayoutParams(0, 0));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    boolean supportsReliefTheme() { return landscape; }

    boolean retroTripActive() { return retroDial != null; }

    View tripTouchTarget() { return tripButton; }

    void setRetroTripListener(View.OnTouchListener listener) {
        this.retroTripListener = listener;
        bindTripTouch();
    }

    private void bindTripTouch() {
        if (retroTripActive() && retroTripListener != null) {
            tripButton.setOnTouchListener(retroTripListener);
            tripButton.setOnLongClickListener(button -> {
                flashRetroTripReset();
                resetTrip.run();
                return true;
            });
        } else {
            HoldAction.attach(tripButton, resetTrip, tripHold);
        }
    }

    void flashRetroTripReset() {
        if (!retroTripActive()) return;
        String visibleTrip = exactTripZero ? "0" : trip;
        StringBuilder allLit = new StringBuilder(visibleTrip.length());
        for (int i = 0; i < visibleTrip.length(); i++) {
            char ch = visibleTrip.charAt(i);
            if (Character.isDigit(ch)) allLit.append('8');
            else if (ch == '.' || ch == ',') allLit.append(ch);
        }
        retroTripFlash = allLit.length() == 0 ? "8" : allLit.toString();
        retroTripFlashUntil = SystemClock.uptimeMillis() + 650;
        invalidate();
    }

    void clearRetroTripReset() {
        retroTripFlash = null;
        retroTripFlashUntil = 0;
        invalidate();
    }

    void setOnRetroChanged(Consumer<Boolean> listener) {
        onRetroChanged = listener;
        if (listener != null) listener.accept(retroTripActive());
    }

    private Consumer<ThemeProfile> onPaletteChanged;

    void setOnPaletteChanged(Consumer<ThemeProfile> listener) {
        onPaletteChanged = listener;
        if (listener != null) listener.accept(theme);
    }

    private android.animation.ValueAnimator paletteAnimator;
    private ThemeProfile paletteDestination;

    private int rpmTipFallback = android.graphics.Color.WHITE;
    private boolean proportionalPreview;
    void setProportionalPreview() { proportionalPreview = true; requestLayout(); invalidate(); }
    private int rpmTipColor() { return theme != null && theme.rpmTipColor != 0 ? theme.rpmTipColor : rpmTipFallback; }

    void transitionTheme(ThemeProfile target, boolean night, boolean animate) {
        rpmTipFallback = night ? android.graphics.Color.WHITE : android.graphics.Color.BLACK;
        invalidate();
        ThemeProfile previous = theme;
        finishPaletteTransition(false);
        if (!animate || !android.animation.ValueAnimator.areAnimatorsEnabled()
                || previous == null || !previous.sameLayout(target) || !previous.name.equals(target.name)
                || java.util.Arrays.equals(previous.palette(), target.palette())) {
            setThemeProfile(target);
            return;
        }
        int[] from = previous.palette(), to = target.palette(), colors = new int[to.length];
        android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofFloat(0f, 1f);
        paletteAnimator = fade;
        paletteDestination = target;
        fade.setDuration(PaletteFade.DURATION_MS);
        fade.addUpdateListener(value -> {
            if (paletteAnimator != fade) return;
            PaletteFade.mix(from, to, target.classic, (float) value.getAnimatedValue(), colors);
            setThemeProfile(target.preview(colors));
        });
        fade.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animator) {
                if (paletteAnimator == fade) finishPaletteTransition(true);
            }
        });
        fade.start();
    }

    void finishPaletteTransition(boolean applyTarget) {
        android.animation.ValueAnimator fade = paletteAnimator;
        ThemeProfile target = paletteDestination;
        paletteAnimator = null;
        paletteDestination = null;
        if (fade == null) return;
        if (fade.isRunning()) fade.cancel();
        if (applyTarget) setThemeProfile(target);
    }

    void setThemeProfile(ThemeProfile profile) {
        if (theme == profile) return;
        boolean wasRetro = retroTripActive();
        boolean sameLayout = theme != null && theme.sameLayout(profile);
        theme = profile;
        if (onPaletteChanged != null) onPaletteChanged.accept(profile);
        if (sameLayout) {
            if (themedTacho != null) themedTacho.applyPalette(profile);
            if (retroDial != null) retroDial.applyPalette(profile);
        } else {
            themedTacho = profile != null && landscape && !profile.retro && !profile.classic
                    ? new ThemeTachometer(profile) : null;
            retroDial = profile != null && landscape && profile.retro
                    ? new Retro7Dial(profile, getResources().getFont(R.font.dseg7_classic_bold_italic),
                            labelFont, numberFont, batteryIcon, coolantIcon, fuelIcon, engineIcon, standIcon)
                    : null;
        }
        if (wasRetro != retroTripActive()) {
            clearRetroTripReset();
            bindTripTouch();
            requestLayout();
            if (onRetroChanged != null) onRetroChanged.accept(retroTripActive());
        }
        if (themedTacho != null) {
            themedHeaderFill = new LinearGradient(13, 14, 13, 68,
                    profile.panelTop, profile.panelBottom, Shader.TileMode.CLAMP);
            themedGearFill = new LinearGradient(13, 156, 13, 295,
                    profile.panelTop, profile.panelBottom, Shader.TileMode.CLAMP);
            paint.setTypeface(numberFont);
            paint.setTextSize(profile.speedSize);
            float widest = 0;
            for (int digit = 0; digit < 10; digit++)
                widest = Math.max(widest, paint.measureText(Integer.toString(digit)));
            // Fixed center, size, and unit anchor regardless of how many digits are shown.
            float halfSlot = Math.min(140, profile.speedX - profile.rpmX - 68);
            themedSpeedSize = font(DashType.SPEED, Math.min(profile.speedSize, profile.speedSize * (2 * halfSlot) / (3 * widest)));
        }
        invalidate();
    }

    void update(Double rpm, Double throttle, String speed, String gear, Double coolant,
                String voltage, boolean adapterVoltage, Double intake,
                Boolean mil, Boolean stand, Boolean reserve, int warningLamps, String trip,
                boolean exactTripZero, String clock,
                int tripNumber) {
        this.rpm = rpm;
        rpmBar.update(rpm, SystemClock.uptimeMillis());
        this.throttle = throttle;
        this.speed = speed;
        this.gear = gear;
        gearMotion.update(gear, SystemClock.uptimeMillis());
        this.coolant = coolant;
        this.voltage = voltage;
        this.adapterVoltage = adapterVoltage;
        this.intake = intake;
        this.mil = mil;
        this.stand = stand;
        this.reserve = reserve;
        this.warningLamps = warningLamps;
        this.trip = trip;
        this.exactTripZero = exactTripZero;
        this.tripNumber = tripNumber;
        this.clock = clock;
        String description = "Velocità " + speed + " km/h. Marcia " + gear
                + ". Giri motore " + rpmText() + ". Farfalla " + throttleText()
                + ". Liquido " + degrees(coolant) + " °C. " + voltageLabel() + " " + voltage
                + " volt. " + (retroTripActive() ? "" : "Aria aspirata " + degrees(intake) + " °C. ")
                + (WarningLamps.enabled(warningLamps, WarningLamps.ENGINE)
                        ? state("Spia motore", mil, "accesa", "spenta") + ". " : "")
                + (WarningLamps.enabled(warningLamps, WarningLamps.SIDESTAND)
                        ? state("Cavalletto", stand, "giù", "su") + ". " : "")
                + (WarningLamps.enabled(warningLamps, WarningLamps.FUEL)
                        ? state("Riserva benzina", reserve, "attiva", "inattiva") + ". " : "")
                + "Ore " + clock + ".";
        if (!description.equals(getContentDescription())) setContentDescription(description);
        String tripDescription = "Trip " + tripNumber + ", " + (retroTripActive() && exactTripZero ? "0" : trip) + " km";
        if (!tripDescription.contentEquals(tripButton.getContentDescription() == null
                ? "" : tripButton.getContentDescription())) {
            tripButton.setContentDescription(tripDescription);
        }
        invalidate();
    }

    private float tripLeft() { return retroTripActive() ? Retro7Dial.TRIP_LEFT : landscape ? 709 : 276; }
    private float tripTop() { return retroTripActive() ? Retro7Dial.TRIP_TOP : landscape ? 13 : 128; }
    private float tripRight() { return retroTripActive() ? Retro7Dial.TRIP_RIGHT : width - 22; }
    private float tripBottom() { return retroTripActive() ? Retro7Dial.TRIP_BOTTOM : tripTop() + 57; }

    // The full-screen page can have a cutout inset on only one side. Center Retro
    // on the physical display axis without drawing over either unsafe edge.
    private float retroCenterOffsetX() {
        if (!retroTripActive() || !(getParent() instanceof View)) return 0f;
        View page = (View) getParent();
        return (page.getPaddingRight() - page.getPaddingLeft()) / 2f;
    }

    private float safeContentWidth(float offsetX) {
        return Math.max(0, getWidth() - 2 * Math.abs(offsetX));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        float offsetX = retroCenterOffsetX();
        float sx = safeContentWidth(offsetX) / width;
        float sy = getHeight() / height;
        if (proportionalPreview || !landscape || retroTripActive()) sx = sy = Math.min(sx, sy);
        float x = (getWidth() - width * sx) / 2 + offsetX;
        float y = (getHeight() - height * sy) / 2;
        int l = Math.round(x + tripLeft() * sx);
        int t = Math.round(y + tripTop() * sy);
        int r = Math.round(x + tripRight() * sx);
        int b = Math.round(y + tripBottom() * sy);
        tripButton.measure(MeasureSpec.makeMeasureSpec(r - l, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(b - t, MeasureSpec.EXACTLY));
        tripButton.layout(l, t, r, b);
    }

    private Runnable frameDrawnListener;

    void setFrameDrawnListener(Runnable listener) { frameDrawnListener = listener; }

    @Override protected void onDraw(Canvas canvas) {
        float offsetX = retroCenterOffsetX();
        float scaleX = safeContentWidth(offsetX) / width;
        float scaleY = getHeight() / height;
        if (scaleX <= 0 || scaleY <= 0) return;
        if (proportionalPreview || !landscape || retroTripActive()) scaleX = scaleY = Math.min(scaleX, scaleY);
        canvas.save();
        canvas.translate((getWidth() - width * scaleX) / 2 + offsetX, (getHeight() - height * scaleY) / 2);
        canvas.scale(scaleX, scaleY);
        float tipLength = proportionalPreview ? 11f : 9f * getResources().getDisplayMetrics().density / scaleX;
        if (retroTripActive()) {
            long now = SystemClock.uptimeMillis();
            boolean flash = retroTripFlash != null && now < retroTripFlashUntil;
            retroDial.draw(canvas, rpmBar.valueAt(now), rpmTipColor(), tipLength, throttle, speed, gear, gearMotion,
                    coolant, voltage, adapterVoltage, clock, trip, tripNumber, flash ? retroTripFlash : null,
                    now, warningLamps, mil, stand, reserve, exactTripZero);
            if (flash || rpmBar.moving(now) || gearMotion.moving(now)) postInvalidateOnAnimation();
        } else if (themedTacho == null) {
            box(canvas, 0, 0, width, height, 20, classicColor(BACKGROUND, p -> p.background));
            header(canvas);
            dial(canvas, scaleY, tipLength);
        } else {
            box(canvas, 0, 0, width, height, 20, theme.background);
            reliefHeader(canvas);
            reliefDial(canvas, tipLength);
        }
        canvas.restore();
        if (frameDrawnListener != null && isShown()) frameDrawnListener.run();
    }

    private int reliefLabel(int surface) {
        return PaletteFade.legible(ThemeProfile.lightSurface(surface) ? ThemeProfile.LIGHT_LABEL : MUTED, surface);
    }

    private float font(DashType field, float size) { return theme == null ? size : theme.font(field, size); }

    private void reliefHeader(Canvas c) {
        reliefPanel(c, 14, 13, 141, 70, themedHeaderFill, false);
        reliefPanel(c, 150, 13, 277, 70, themedHeaderFill, false);
        reliefPanel(c, 286, 13, 413, 70, themedHeaderFill, false);
        reliefPanel(c, 422, 13, 549, 70, themedHeaderFill, false);
        reliefPanel(c, 558, 13, 700, 70, themedHeaderFill, false);
        reliefPanel(c, tripLeft(), tripTop(), tripRight(), tripTop() + 57, themedHeaderFill, false);
        reliefTile(c, 24, "FARFALLA", throttleText(), "", DashType.THROTTLE);
        reliefTile(c, 160, "LIQUIDO", degrees(coolant), "°C", DashType.TEMP);
        reliefTile(c, 296, adapterVoltage ? "TENS. ADATTATORE" : "BATTERIA", voltage, "V",
                DashType.BATTERY);
        reliefTile(c, 432, "ARIA", degrees(intake), "°C", DashType.TEMP);
        reliefTile(c, 568, "ORA", clock, "", DashType.CLOCK);
        float edge = tripRight() - 10;
        tripHold.draw(c, tripLeft(), tripTop(), tripRight(), tripTop() + 57, 10, theme.accent);
        text(c, "TRIP " + tripNumber, edge, 33, 13, reliefLabel(theme.panelTop), labelFont, Paint.Align.RIGHT);
        float unit = text(c, "km", edge, 59, 14, reliefLabel(theme.panelBottom), unitFont, Paint.Align.RIGHT);
        text(c, trip, edge - unit - 5, 59, font(DashType.TRIP, 25), theme.readoutColor, numberFont, Paint.Align.RIGHT);
    }

    private void reliefTile(Canvas c, float x, String title, String value, String unit, DashType field) {
        text(c, title, x, 33, 13, reliefLabel(theme.panelTop), labelFont, Paint.Align.LEFT);
        paint.setTypeface(numberFont);
        float base = 25;
        paint.setTextSize(base);
        float size = font(field, Math.min(base, 96 * base / Math.max(1, paint.measureText(value))));
        float w = text(c, value, x, 59, size, theme.readoutColor, numberFont, Paint.Align.LEFT);
        text(c, unit, x + w + 4, 59, 13, theme.readoutColor, unitFont, Paint.Align.LEFT);
    }

    private void reliefPanel(Canvas c, float x, float y, float right, float bottom,
                             LinearGradient fill, boolean featured) {
        box(c, x, y + 3, right, bottom + 5, 11, 0xff0a0c0e);
        box(c, x, y, right, bottom, 11, featured ? 0xff75553e : 0xff4b545d);
        paint.setColor(WHITE);
        paint.setShader(fill);
        c.drawRoundRect(x + 1, y + 1, right - 1, bottom - 1, 10, 10, paint);
        paint.setShader(null);
    }

    private void reliefDial(Canvas c, float tipLength) {
        long now = SystemClock.uptimeMillis();
        themedTacho.draw(c, TachoScale.fill(rpmBar.valueAt(now)), numberFont, rpmTipColor(), tipLength);
        if (rpmBar.moving(now)) postInvalidateOnAnimation();
        text(c, "GIRI / MIN", theme.rpmX, 209, 15, reliefLabel(theme.background), labelFont, Paint.Align.CENTER);
        text(c, rpmText(), theme.rpmX, 245, font(DashType.RPM, 35), theme.readoutColor, numberFont, Paint.Align.CENTER);
        text(c, speed, theme.speedX, 284, themedSpeedSize, theme.speedColor, numberFont, Paint.Align.CENTER);
        text(c, "km/h", theme.speedX + 152, 272, 25, theme.accent, unitFont, Paint.Align.LEFT);

        float gearLeft = theme.gearX - 57, gearRight = theme.gearX + 57;
        reliefPanel(c, gearLeft, 155, gearRight, 293, themedGearFill, true);
        drawGear(c, gearLeft, 155, gearRight, 293, theme.gearX, 259, font(DashType.GEAR, theme.gearSize), now);
        float lampX = theme.hook ? 154 : 24;
        if (WarningLamps.enabled(warningLamps, WarningLamps.FUEL))
            reliefLamp(c, fuelIcon, reserve, lampX);
        if (WarningLamps.enabled(warningLamps, WarningLamps.ENGINE))
            reliefLamp(c, engineIcon, mil, lampX + 36);
        if (WarningLamps.enabled(warningLamps, WarningLamps.SIDESTAND))
            reliefLamp(c, standIcon, stand, lampX + 72);
    }

    private void reliefLamp(Canvas c, Drawable icon, Boolean state, float x) {
        box(c, x, 320, x + 31, 347, 6, theme.panelBottom);
        drawIcon(c, icon, Boolean.TRUE.equals(state) ? YELLOW : OFF, x + 4, 324, 23, 18);
    }


    private int classicColor(int fallback, java.util.function.ToIntFunction<ThemeProfile> color) {
        return theme != null && theme.classic ? color.applyAsInt(theme) : fallback;
    }

    private boolean classicLight() {
        return theme != null && theme.classic && ThemeProfile.lightSurface(theme.background);
    }

    private int classicTone(int color) {
        if (paletteAnimator != null && theme != null && theme.classic && (color == WHITE || color == MUTED)) {
            return PaletteFade.legible(classicLight() ? ThemeProfile.LIGHT_LABEL : color, theme.background);
        }
        if (!classicLight()) return color;
        if (color == WHITE) return ThemeProfile.LIGHT_INK;
        if (color == MUTED || color == OFF) return ThemeProfile.LIGHT_LABEL;
        if (color == RED) return 0xffaa2420;
        if (color == GREEN) return 0xff216739;
        if (color == BLUE) return 0xff166381;
        if (color == YELLOW) return 0xff785500;
        if (color == ORANGE) return 0xffa53a00;
        return color;
    }

    private void header(Canvas canvas) {
        float throttleRight = landscape ? 192 : width - 14;
        box(canvas, 14, 13, throttleRight, 70, 10, classicColor(SURFACE, p -> p.panelTop));
        text(canvas, "FARFALLA", 22, 33, 13, classicTone(MUTED), labelFont, Paint.Align.LEFT);
        text(canvas, throttleText(), throttleRight - 10, 34, font(DashType.THROTTLE, 18), classicColor(AMBER, p -> p.accent), numberFont, Paint.Align.RIGHT);
        bar(canvas, 22, 44, throttleRight - 34, 13, 14, throttle == null ? 0 : throttle / 100, false, 0);

        float first = landscape ? 215 : 22;
        float step = landscape ? 148 : 137;
        float readoutY = landscape ? 20 : 80;
        readout(canvas, coolantIcon, temperatureColour(coolant, false), degrees(coolant), "°C", first, readoutY, DashType.TEMP);
        float voltageX = first + step;
        readout(canvas, batteryIcon, voltage.equals("-") || voltage.equals("-") ? OFF : GREEN, voltage, "V", voltageX, readoutY, DashType.BATTERY);
        if (adapterVoltage) text(canvas, "ADATT.", voltageX + 40, readoutY + 43, 10, classicTone(MUTED), labelFont, Paint.Align.LEFT);
        readout(canvas, airIcon, temperatureColour(intake, true), degrees(intake), "°C",
                first + 2 * step, readoutY, DashType.TEMP);

        float top = tripTop();
        if (!landscape) line(canvas, 20, 124, width - 20, classicLight() ? theme.track : TRACK);
        box(canvas, tripLeft(), top, tripRight(), top + 57, 10,
                tripButton.isPressed() || tripButton.isFocused()
                        ? classicColor(TRACK, p -> p.track) : classicColor(SURFACE, p -> p.panelBottom));
        tripHold.draw(canvas, tripLeft(), top, tripRight(), top + 57, 10, 0xfff66b17);
        float tripEdge = tripRight() - 10;
        text(canvas, "TRIP " + tripNumber, tripEdge, top + 18, 13, classicTone(WHITE), labelFont, Paint.Align.RIGHT);
        float unitWidth = text(canvas, "km", tripEdge, top + 45, 14, classicTone(WHITE), unitFont, Paint.Align.RIGHT);
        text(canvas, trip, tripEdge - unitWidth - 5, top + 45, font(DashType.TRIP, 25), classicTone(WHITE), numberFont, Paint.Align.RIGHT);
        paint.setTypeface(numberFont);
        float clockBase = landscape ? 23 : 21;
        paint.setTextSize(clockBase);
        float clockLimit = landscape ? 76 : 90;
        float clockSize = font(DashType.CLOCK, clockBase * Math.min(1f, clockLimit / Math.max(1f, paint.measureText(clock))));
        float clockBaseline = landscape ? readoutY + 25 : top + 35;
        text(canvas, clock, tripLeft() - 13, clockBaseline, clockSize, classicColor(WHITE, p -> p.readoutColor), numberFont, Paint.Align.RIGHT);
        line(canvas, 20, dialY - 5, width - 20, classicLight() ? theme.track : TRACK);
    }

    private void tile(Canvas canvas, String label, String value, String unit, float x, float y) {
        text(canvas, label, x, y, 13, classicTone(MUTED), labelFont, Paint.Align.LEFT);
        float valueWidth = text(canvas, value, x, y + 27, 25, classicTone(WHITE), numberFont, Paint.Align.LEFT);
        text(canvas, unit, x + valueWidth + 5, y + 27, 14, classicTone(MUTED), unitFont, Paint.Align.LEFT);
    }

    private void dial(Canvas canvas, float scaleY, float tipLength) {
        float left = 25;
        float length = width - 50;
        float barY = dialY + 23;
        long frameTime = SystemClock.uptimeMillis();
        bar(canvas, left, barY, length, Math.min(tachometerPixels / scaleY, 34), TachoScale.DEFAULT_SEGMENTS,
                TachoScale.fill(rpmBar.valueAt(frameTime)), true, tipLength);
        if (rpmBar.moving(frameTime)) postInvalidateOnAnimation();
        int tickStep = landscape ? 1 : 2;
        for (int tick = 0; tick <= TachoScale.MAX_MARK; tick += tickStep) {
            float x = left + tick * (length - 6) / TachoScale.MAX_MARK + 2;
            text(canvas, Integer.toString(tick), x, barY - 6, font(DashType.RPM, 14),
                    TachoScale.isRedMark(tick) ? classicTone(RED) : classicTone(MUTED), numberFont, Paint.Align.CENTER);
        }

        float gearX = landscape ? 732 : 310;
        float gearRight = landscape ? 862 : 423;
        float gearTop = dialY + (landscape ? 66 : 108);
        float bottom = landscape ? 341 : 470;
        float speedLeft = landscape ? 219 : 16;
        float speedRight = landscape ? 674 : 296;
        float baseline = landscape ? 301 : 416;
        if (landscape) {
            text(canvas, rpmText(), 26, 174, font(DashType.RPM, 37), classicTone(WHITE), numberFont, Paint.Align.LEFT);
            text(canvas, "giri/min", 27, 199, 16, classicTone(MUTED), unitFont, Paint.Align.LEFT);
            if (WarningLamps.enabled(warningLamps, WarningLamps.FUEL))
                lamp(canvas, fuelIcon, reserve, 12, bottom - 96);
            if (WarningLamps.enabled(warningLamps, WarningLamps.ENGINE))
                lamp(canvas, engineIcon, mil, 12, bottom - 48);
            if (WarningLamps.enabled(warningLamps, WarningLamps.SIDESTAND))
                lamp(canvas, standIcon, stand, 68, bottom - 48);
        } else {
            if (WarningLamps.enabled(warningLamps, WarningLamps.FUEL))
                lamp(canvas, fuelIcon, reserve, 16, 252);
            if (WarningLamps.enabled(warningLamps, WarningLamps.ENGINE))
                lamp(canvas, engineIcon, mil, 66, 252);
            if (WarningLamps.enabled(warningLamps, WarningLamps.SIDESTAND))
                lamp(canvas, standIcon, stand, 116, 252);
            float rpmWidth = text(canvas, rpmText(), 177, 277, font(DashType.RPM, 18), classicTone(MUTED), numberFont, Paint.Align.LEFT);
            text(canvas, "giri/min", 177 + rpmWidth + 4, 277, 18, classicTone(MUTED), unitFont, Paint.Align.LEFT);
        }

        box(canvas, speedLeft, gearTop, speedRight, bottom, 12, classicColor(SURFACE, p -> p.panelBottom));
        drawSpeed(canvas, (speedLeft + speedRight) / 2, baseline, speedRight - speedLeft);
        box(canvas, gearX, gearTop, gearRight, bottom, 12, classicColor(SURFACE, p -> p.panelTop));
        float gearCentre = (gearX + gearRight) / 2;
        drawGear(canvas, gearX, gearTop, gearRight, bottom, gearCentre,
                (gearTop + bottom) / 2f, font(DashType.GEAR, landscape ? 122 : 102), frameTime);
    }

    private void drawSpeed(Canvas canvas, float centre, float baseline, float cardWidth) {
        float numberSize = landscape ? 160 : 131;
        float unitSize = landscape ? 23 : 18;
        final float gap = 9, padding = 13;
        paint.setTypeface(unitFont);
        paint.setTextSize(unitSize);
        float unitX = centre + cardWidth / 2f - padding - paint.measureText("km/h");
        paint.setTypeface(numberFont);
        paint.setTextSize(numberSize);
        android.graphics.Rect ink = speedInk;
        paint.getTextBounds(speed, 0, speed.length(), ink);
        float available = 2 * (unitX - gap - centre);
        if (ink.width() > available && available > 0) {
            numberSize *= available / ink.width();
            paint.setTextSize(numberSize);
            paint.getTextBounds(speed, 0, speed.length(), ink);
        }
        numberSize = font(DashType.SPEED, numberSize);
        paint.setTextSize(numberSize);
        paint.getTextBounds(speed, 0, speed.length(), ink);
        // Centre the digits optically. The unit stays in its own fixed slot.
        text(canvas, speed, centre - (ink.left + ink.right) / 2f, baseline, numberSize,
                classicColor(WHITE, p -> p.speedColor), numberFont, Paint.Align.LEFT);
        text(canvas, "km/h", unitX, baseline, unitSize, classicColor(ORANGE, p -> p.accent),
                unitFont, Paint.Align.LEFT);
    }

    private void readout(Canvas canvas, Drawable icon, int colour, String value, String unit, float x, float y, DashType field) {
        int iconSize = landscape ? 32 : 27;
        drawIcon(canvas, icon, classicTone(colour), x, y + (32 - iconSize) / 2f, iconSize, iconSize);
        float start = x + iconSize + (landscape ? 8 : 5);
        float valueWidth = text(canvas, value, start, y + 25, font(field, landscape ? 25 : 21),
                classicColor(WHITE, p -> p.readoutColor), numberFont, Paint.Align.LEFT);
        text(canvas, unit, start + valueWidth + 4, y + 25, 14, classicColor(MUTED, p -> p.readoutColor), unitFont, Paint.Align.LEFT);
    }

    private void lamp(Canvas canvas, Drawable icon, Boolean state, float x, float y) {
        float size = landscape ? 48 : 43;
        int colour = Boolean.TRUE.equals(state) ? YELLOW : OFF;
        box(canvas, x, y, x + size, y + 37, 7, classicLight() ? theme.panelTop : SURFACE);
        drawIcon(canvas, icon, classicTone(colour), x + (size - 33) / 2, y + 4, 33, 27);
        if (state == null) text(canvas, "-", x + size - 4, y + 33, 10, classicTone(MUTED), numberFont, Paint.Align.RIGHT);
    }

    private void drawIcon(Canvas canvas, Drawable icon, int colour, float x, float y, int width, int height) {
        canvas.save();
        canvas.translate(x, y);
        icon.setBounds(0, 0, width, height);
        icon.setTint(colour);
        icon.draw(canvas);
        canvas.restore();
    }

    static int temperatureColour(Double temperature, boolean air) {
        if (temperature == null) return OFF;
        if (!air) return temperature <= 70 ? BLUE : temperature <= 98 ? GREEN : RED;
        if (temperature <= 15) return BLUE;
        if (temperature <= 23) return YELLOW;
        return temperature <= 27 ? ORANGE : RED;
    }

    private static String degrees(Double temperature) {
        return temperature == null ? "-" : Long.toString(Math.round(temperature));
    }

    private static String state(String label, Boolean value, String on, String off) {
        return label + " " + (value == null ? "non disponibile" : value ? on : off);
    }

    private void bar(Canvas canvas, float x, float y, float length, float height,
                     int count, double amount, boolean tachometer, float tipLength) {
        float step = length / count;
        float slant = tachometer ? 4 : 3;
        float gap = tachometer ? 3 : 4;
        float shapeWidth = step - gap + slant;
        int last = Math.min(count - 1, (int) Math.ceil(amount * count) - 1);
        float front = x + last * step + shapeWidth * (float) (amount * count - last);
        for (int index = 0; index < count; index++) {
            boolean red = tachometer && TachoScale.isRedSegment(index, count);
            float start = x + index * step;
            path.reset();
            path.moveTo(start + slant, y);
            path.lineTo(start + step - gap + slant, y);
            path.lineTo(start + step - gap, y + height);
            path.lineTo(start, y + height);
            path.close();
            paint.setColor(red ? (classicLight() ? 0xffe0b2b0 : 0xff523032) : classicColor(TRACK, p -> p.track));
            canvas.drawPath(path, paint);
            float fill = (float) Math.max(0, Math.min(1, amount * count - index));
            if (fill <= 0) continue;
            canvas.save();
            canvas.clipRect(start, y, start + shapeWidth * fill, y + height);
            paint.setColor(red ? classicTone(RED) : classicColor(tachometer ? ORANGE : AMBER, p -> p.accent));
            canvas.drawPath(path, paint);
            if (tachometer && canvas.clipRect(front - tipLength, y, front, y + height)) {
                paint.setColor(rpmTipColor());
                canvas.drawPath(path, paint);
            }
            canvas.restore();
        }
    }

    private void drawGear(Canvas canvas, float left, float top, float right, float bottom,
                          float centre, float baseline, float size, long now) {
        if (!gearMotion.moving(now)) {
            drawGearText(canvas, gear, centre, baseline, size);
            return;
        }
        float clipTop = top + 6, clipBottom = bottom - 4;
        float offset = gearMotion.direction() * (clipBottom - clipTop);
        float progress = gearMotion.amount(now);
        canvas.save();
        canvas.clipRect(left, clipTop, right, clipBottom);
        drawGearText(canvas, gearMotion.previous(), centre, baseline - offset * progress, size);
        drawGearText(canvas, gear, centre, baseline + offset * (1f - progress), size);
        canvas.restore();
        postInvalidateOnAnimation();
    }

    private void drawGearText(Canvas canvas, String label, float centre, float baseline, float size) {
        boolean classic = themedTacho == null;
        int color = "N".equals(label) ? classicTone(GREEN) : "-".equals(label) ? classicTone(MUTED)
                : classic ? classicColor(AMBER, p -> p.gear) : theme.gear;
        if (!classic && "N".equals(label))
            color = PaletteFade.legible(ThemeProfile.lightSurface(theme.panelBottom) ? 0xff216739 : GREEN,
                    theme.panelBottom);
        else if (!classic && "-".equals(label)) color = reliefLabel(theme.panelBottom);
        if (classic) {
            paint.setTypeface(numberFont);
            paint.setTextSize(size);
            paint.getTextBounds(label, 0, label.length(), gearInk);
            text(canvas, label, centre - (gearInk.left + gearInk.right) / 2f,
                    baseline - (gearInk.top + gearInk.bottom) / 2f, size, color, numberFont, Paint.Align.LEFT);
        } else text(canvas, label, centre, baseline, size, color, numberFont, Paint.Align.CENTER);
    }

    private void box(Canvas canvas, float left, float top, float right, float bottom, float radius, int color) {
        paint.setColor(color);
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint);
    }

    private void line(Canvas canvas, float start, float y, float end, int color) {
        paint.setColor(color);
        paint.setStrokeWidth(1);
        canvas.drawLine(start, y, end, y, paint);
    }

    private float text(Canvas canvas, String value, float x, float y, float size,
                       int color, Typeface face, Paint.Align alignment) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setTextAlign(alignment);
        paint.setColor(color);
        canvas.drawText(value, x, y, paint);
        return paint.measureText(value);
    }

    private String throttleText() {
        return throttle == null ? "-" : Math.round(throttle) + "%";
    }

    private String rpmText() {
        return rpm == null ? "-" : Long.toString(Math.round(rpm));
    }

    private String voltageLabel() {
        return adapterVoltage ? "TENS. ADATTATORE" : "BATTERIA";
    }
}
