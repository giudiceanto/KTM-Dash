package it.antoniogiudice.ktm690dash;

/** Shared display scale. Neither value changes the OBD readings or controls the engine. */
final class TachoScale {
    static final int MAX_RPM = 10000;
    static final int RED_FROM_RPM = 8000;
    static final int MAX_MARK = MAX_RPM / 1000;
    static final int DEFAULT_SEGMENTS = 40;

    private TachoScale() {}

    static double fill(double rpm) {
        return Math.max(0, Math.min(1, rpm / MAX_RPM));
    }

    static boolean isRedMark(int mark) {
        return mark * 1000 >= RED_FROM_RPM;
    }

    static boolean isRedSegment(int index, int count) {
        return index * MAX_RPM >= RED_FROM_RPM * count;
    }
}
