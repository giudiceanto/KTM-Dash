package it.antoniogiudice.ktm690dash;

enum DashType {
    SPEED("Velocit\u00e0", "speed"), GEAR("Marcia", "gear"), RPM("Contagiri", "rpm"),
    TRIP("Trip", "trip"), TEMP("Temperature", "temperature"), BATTERY("Batteria", "battery"),
    CLOCK("Orario", "clock"), THROTTLE("Apertura farfalla", "throttle");
    static final int MIN = 75, MAX = 150, STEP = 5, DEFAULT = 100;
    final String label, key;
    DashType(String label, String key) { this.label = label; this.key = key; }
    static int[] defaults() {
        int[] values = new int[values().length];
        java.util.Arrays.fill(values, DEFAULT);
        return values;
    }
}
