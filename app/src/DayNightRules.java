package it.antoniogiudice.ktm690dash;

import java.time.ZonedDateTime;

final class DayNightRules {
    private DayNightRules() {}

    static boolean scheduleNight(int minute, int day, int night) {
        if (day == night) return false;
        return day < night ? minute < day || minute >= night : minute >= night && minute < day;
    }

    /** NOAA fractional-year approximation at local noon. Horizon includes typical refraction. */
    static boolean solarNight(ZonedDateTime time, double latitude, double longitude) {
        double g = 2 * Math.PI * (time.getDayOfYear() - 1) / time.toLocalDate().lengthOfYear();
        double eq = 229.18 * (.000075 + .001868 * Math.cos(g) - .032077 * Math.sin(g)
                - .014615 * Math.cos(2*g) - .040849 * Math.sin(2*g));
        double decl = .006918 - .399912 * Math.cos(g) + .070257 * Math.sin(g)
                - .006758 * Math.cos(2*g) + .000907 * Math.sin(2*g)
                - .002697 * Math.cos(3*g) + .00148 * Math.sin(3*g);
        double minutes = time.getHour() * 60 + time.getMinute() + time.getSecond() / 60.0
                - time.getOffset().getTotalSeconds() / 60.0 + eq + longitude * 4;
        double ha = Math.toRadians(((minutes % 1440 + 1440) % 1440) / 4 - 180);
        double lat = Math.toRadians(latitude);
        double elevation = Math.sin(lat) * Math.sin(decl) + Math.cos(lat) * Math.cos(decl) * Math.cos(ha);
        return elevation < Math.sin(Math.toRadians(-.833));
    }

    static boolean withTunnel(boolean baseNight, boolean tunnelNight) { return baseNight || tunnelNight; }

    static final class Light {
        static final long DWELL_MS = 3500;
        static final float NIGHT_LUX = 15, DAY_LUX = 40;
        private Boolean night, candidate;
        private long since;
        private float lux = Float.NaN, dayReference = Float.NaN;

        void reset() { night = candidate = null; lux = dayReference = Float.NaN; }
        void sample(float lux) { if (Float.isFinite(lux) && lux >= 0) this.lux = lux; }

        boolean evaluate(long timestamp, boolean fallback) {
            if (Float.isNaN(lux)) return fallback;
            boolean current = night != null ? night : fallback;
            // Use the last light level already accepted as Day. This keeps the dead band
            // in sun but lets a moderately lit room return to its starting palette.
            if (!current && lux > NIGHT_LUX) dayReference = lux;
            float recoveryLux = Float.isNaN(dayReference) ? DAY_LUX
                    : Math.min(DAY_LUX, Math.max(Math.nextUp(NIGHT_LUX), dayReference * .8f));
            Boolean proposed = lux <= NIGHT_LUX ? Boolean.TRUE : lux >= recoveryLux ? Boolean.FALSE : null;
            if (proposed == null || proposed == current) {
                candidate = null;
                if (proposed != null) night = current;
                return current;
            }
            if (!proposed.equals(candidate)) { candidate = proposed; since = timestamp; }
            if (timestamp - since >= DWELL_MS) {
                night = candidate;
                candidate = null;
                return night;
            }
            return current;
        }
    }
}
