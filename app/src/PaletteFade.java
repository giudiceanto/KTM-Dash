package it.antoniogiudice.ktm690dash;

final class PaletteFade {
    static final long DURATION_MS = 1000;
    private PaletteFade() {}

    static void mix(int[] from, int[] to, boolean classic, float ratio, int[] out) {
        if (ratio <= 0 || ratio >= 1) {
            System.arraycopy(ratio <= 0 ? from : to, 0, out, 0, out.length);
            return;
        }
        for (int i = 0; i < out.length; i++) out[i] = rgb(from[i], to[i], ratio);
        // Never allow normally legible values to blend into an intermediate surface.
        int speedPanel = classic ? 2 : 0;
        int gearPanel = 1;
        preserveInk(from, to, out, 6, speedPanel);
        preserveInk(from, to, out, 4, gearPanel);
        preserveInk(from, to, out, 3, 0);
        preserveInk(from, to, out, 7, 0);
    }

    private static void preserveInk(int[] from, int[] to, int[] out, int ink, int panel) {
        if (ThemeProfile.contrast(from[ink], from[panel]) >= 4.5
                && ThemeProfile.contrast(to[ink], to[panel]) >= 4.5)
            out[ink] = legible(out[ink], out[panel]);
    }

    static int legible(int ink, int surface) {
        if (ThemeProfile.contrast(ink, surface) >= 4.5) return ink;
        return ThemeProfile.contrast(0xff000000, surface) > ThemeProfile.contrast(0xffffffff, surface)
                ? 0xff000000 : 0xffffffff;
    }

    private static int rgb(int from, int to, float t) {
        return 0xff000000 | component(from, to, t, 16) | component(from, to, t, 8) | component(from, to, t, 0);
    }
    private static int component(int a, int b, float t, int shift) {
        int f = (a >>> shift) & 255, k = (b >>> shift) & 255;
        return Math.round(f + (k - f) * t) << shift;
    }
}
