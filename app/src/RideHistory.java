package it.antoniogiudice.ktm690dash;

import android.content.SharedPreferences;

final class RideHistory {
    private static final String LAST = "stats_last";
    private static final String TOTAL = "stats_total";
    private static final String PENDING = "stats_pending";
    private final SharedPreferences preferences;

    RideHistory(SharedPreferences preferences) {
        this.preferences = preferences;
        // A checkpoint left by an interrupted process is a completed session on the next launch.
        RideStats pending = read(PENDING);
        if (pending.available()) finish(preferences.edit().remove(RideChart.LAST_KEY), pending).apply();
    }

    RideStats last() { return read(LAST); }
    RideStats total() { return read(TOTAL); }

    void checkpoint(SharedPreferences.Editor editor, RideStats ride) {
        if (ride.available()) write(editor, PENDING, ride);
    }

    SharedPreferences.Editor finish(SharedPreferences.Editor editor, RideStats ride) {
        if (!ride.available()) return editor;
        write(editor, LAST, ride);
        write(editor, TOTAL, total().plus(ride));
        editor.remove(PENDING + "_km").remove(PENDING + "_ms").remove(PENDING + "_max");
        return editor;
    }

    void restore(SharedPreferences.Editor editor, RideStats last, RideStats total) {
        editor.remove(RideChart.LAST_KEY);
        write(editor, LAST, last);
        write(editor, TOTAL, total);
        editor.remove(PENDING + "_km").remove(PENDING + "_ms").remove(PENDING + "_max");
    }

    private RideStats read(String key) {
        return new RideStats(Double.longBitsToDouble(preferences.getLong(key + "_km", 0)),
                preferences.getLong(key + "_ms", 0),
                Double.longBitsToDouble(preferences.getLong(key + "_max", 0)));
    }

    private void write(SharedPreferences.Editor editor, String key, RideStats stats) {
        editor.putLong(key + "_km", Double.doubleToLongBits(stats.kilometres))
                .putLong(key + "_ms", stats.durationMs)
                .putLong(key + "_max", Double.doubleToLongBits(stats.topSpeed));
    }
}
