package it.antoniogiudice.ktm690dash;

import java.util.Arrays;

public final class PaletteFadeTest {
    public static void main(String[] args) {
        int[] day = ThemeProfile.classicDayPalette();
        int[] night = ThemeProfile.CLASSIC.palette();
        int[] mixed = new int[day.length];
        for (int i = 0; i <= 100; i++) {
            PaletteFade.mix(day, night, true, i / 100f, mixed);
            if (ThemeProfile.contrast(mixed[6], mixed[2]) < 4.5)
                throw new AssertionError("Speed was not legible at phase " + i);
            if (i == 0 && !Arrays.equals(day, mixed) || i == 100 && !Arrays.equals(night, mixed))
                throw new AssertionError("Frame must preserve saved endpoints");
            if (i == 50 && (mixed[0] == day[0] || mixed[0] == night[0]))
                throw new AssertionError("Expected intermediate color");
        }
        System.out.println("PaletteFadeTest OK");
    }
}
