package it.antoniogiudice.ktm690dash;

public final class DemoDriveTest {
    public static void main(String[] args) {
        int gears = 0, peakFrames = 0;
        boolean twoDigits = false, threeDigits = false, crossover = false;
        int previous = 0;
        for (int ms = 0; ms < 21_000; ms += 10) {
            DemoDrive.Sample s = DemoDrive.sample(ms / 1000.0);
            gears |= 1 << s.gear;
            int kmh = (int) Math.round(s.speed);
            twoDigits |= kmh == 99;
            threeDigits |= kmh == 100;
            crossover |= previous == 99 && kmh == 100;
            if (s.rpm == TachoScale.MAX_RPM && s.throttle == 100 && kmh >= 100) peakFrames++;
            if (s.rpm > TachoScale.MAX_RPM || s.throttle > 100 || s.speed > 150) throw new AssertionError("demo limits");
            previous = kmh;
        }
        if (gears != 127 || !twoDigits || !threeDigits || !crossover || peakFrames < 50)
            throw new AssertionError("demo must show the rollover and sustained full-scale values");
        if (DemoDrive.sample(21).gear != 0 || DemoDrive.sample(21).speed != 0)
            throw new AssertionError("demo cycle must restart in neutral");
        System.out.println("PASS: demo 99 to 100 km/h, neutral to sixth, held 10000 rpm and 100% throttle");
    }
}
