package it.antoniogiudice.ktm690dash;

public final class ThemePaletteTest {
    public static void main(String[] args) {
        ThemeProfile[] themes = { ThemeProfile.CLASSIC, ThemeProfile.RELIEF, ThemeProfile.RETRO7 };
        for (ThemeProfile theme : themes) {
            require(theme.hasReadableContrast(), "built-in palette must remain readable: " + theme.name);
            require(theme.speedColor == ThemeProfile.SPEED_WHITE, "stock speed stays white");
            ThemeProfile daylight = theme.preview(theme.defaultDayPalette());
            require(ThemeProfile.lightSurface(daylight.background) && daylight.hasReadableContrast(),
                    "readable built-in Day preset: " + theme.name);
            require(daylight.sameLayout(theme) && daylight.speedColor == ThemeProfile.LIGHT_INK,
                    "Day changes colors only: " + theme.name);
            int[] custom = theme.palette();
            custom[0] = 0xff123456;
            ThemeProfile customTheme = theme.preview(custom);
            require(!customTheme.builtIn() && customTheme.defaultDayPalette()[0] == custom[0],
                    "personal themes keep their own Day palette");
            int[] draft = theme.palette();
            draft[6] = 0xffb2ecff;
            ThemeProfile changed = theme.preview(draft);
            require(changed.hasReadableContrast(), "pale blue speed is readable");
            require(changed.speedColor == 0xffb2ecff && changed.accent == theme.accent,
                    "speed color is independent of tachometer and unit");
            require(changed.classic == theme.classic && changed.retro == theme.retro && changed.hook == theme.hook,
                    "editing colors preserves layout");
            require(theme.speedColor == ThemeProfile.SPEED_WHITE, "preview never mutates its base");
            draft[6] = changed.background;
            require(!ThemeProfile.readablePalette(draft), "warn when speed digits blend into the background");
            require(changed.speedColor == 0xffb2ecff, "profile does not retain mutable draft array");
        }
        ThemeProfile day = ThemeProfile.CLASSIC.preview(ThemeProfile.classicDayPalette());
        require(day.classic && ThemeProfile.lightSurface(day.background), "Classic Day has a light surface");
        require(day.hasReadableContrast() && day.speedColor == ThemeProfile.LIGHT_INK,
                "Classic Day retains readable dark numerals and accents");
        int[] customReadout = day.palette();
        customReadout[7] = 0xff002244;
        require(day.preview(customReadout).readoutColor == 0xff002244 && day.speedColor == ThemeProfile.LIGHT_INK,
                "readout color is independent of speed color");
        require("#00A2FF".equals(ThemeProfile.hex(0xff00a2ff)), "canonical hex format");
        System.out.println("PASS: default theme contrast, independent speed colors, low contrast warning, immutable preview");
    }
    private static void require(boolean good, String message) {
        if (!good) throw new AssertionError(message);
    }
}
