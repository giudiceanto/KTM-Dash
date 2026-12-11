package it.antoniogiudice.ktm690dash;

/** Repeating demonstration only. The actual OBD path never uses these values. */
final class DemoDrive {
    private static final double STEP = 3;
    private static final int[] SPEED_START = {0, 0, 22, 47, 72, 108, 132};
    private static final int[] SPEED_END = {0, 22, 47, 72, 108, 132, 150};

    static final class Sample {
        final int gear;
        final double speed, rpm, throttle, load;
        Sample(int gear, double speed, double rpm, double throttle, double load) {
            this.gear = gear;
            this.speed = speed;
            this.rpm = rpm;
            this.throttle = throttle;
            this.load = load;
        }
    }

    static Sample sample(double seconds) {
        double cycle = Math.max(0, seconds) % (STEP * SPEED_START.length);
        int gear = (int) (cycle / STEP);
        double t = Math.min(1, (cycle - gear * STEP) / 2.45);
        double load = t * t * (3 - 2 * t);
        double speed = SPEED_START[gear] + (SPEED_END[gear] - SPEED_START[gear]) * load;
        double rpmStart = gear == 0 ? 1450 : 2950 + gear * 360;
        double rpmTop = gear == 0 ? 2400 : gear >= 5 ? TachoScale.MAX_RPM : 5700 + gear * 470;
        double throttleStart = gear == 0 ? 4 : 12;
        double throttleTop = gear == 0 ? 17 : gear >= 5 ? 100 : 55 + gear * 8;
        return new Sample(gear, speed, rpmStart + (rpmTop - rpmStart) * load,
                throttleStart + (throttleTop - throttleStart) * load, load);
    }
}
