package it.antoniogiudice.ktm690dash;

import java.time.ZonedDateTime;

public final class DayNightRulesTest {
    private static void expect(boolean expected, boolean actual, String label) {
        if (expected != actual) throw new AssertionError(label);
    }
    private static boolean catania(String local) {
        return DayNightRules.solarNight(ZonedDateTime.parse(local + "[Europe/Rome]"), 37.5, 15.09);
    }
    public static void main(String[] args) {
        expect(true, DayNightRules.scheduleNight(419, 420, 1200), "before day");
        expect(false, DayNightRules.scheduleNight(420, 420, 1200), "day boundary");
        expect(true, DayNightRules.scheduleNight(1200, 420, 1200), "night boundary");
        expect(false, DayNightRules.scheduleNight(30, 1200, 420), "day spans midnight");
        expect(true, DayNightRules.scheduleNight(420, 1200, 420), "night if day wraps");
        expect(true, catania("2026-12-10T07:00:00+01:00"), "winter pre-sunrise");
        expect(false, catania("2026-12-10T07:30:00+01:00"), "winter sunrise has passed");
        expect(false, catania("2026-12-10T16:30:00+01:00"), "winter pre-sunset");
        expect(true, catania("2026-12-10T17:00:00+01:00"), "winter sunset has passed");
        expect(false, catania("2026-06-21T20:10:00+02:00"), "summer daylight with DST");
        expect(true, catania("2026-06-21T21:00:00+02:00"), "summer sunset has passed");
        expect(false, DayNightRules.solarNight(ZonedDateTime.parse("2026-06-21T01:00:00Z"), 85, 0), "polar day");
        expect(true, DayNightRules.solarNight(ZonedDateTime.parse("2026-12-21T12:00:00Z"), 85, 0), "polar night");
        DayNightRules.Light light = new DayNightRules.Light();
        expect(false, light.evaluate(0, false), "sensor absent day fallback");
        expect(true, light.evaluate(0, true), "sensor absent night fallback");
        light.sample(10);
        expect(false, light.evaluate(0,false), "start dim dwell");
        expect(false, light.evaluate(2000,false), "short shadow ignored");
        light.sample(42);
        expect(false, light.evaluate(2100,false), "exit shadow");
        light.sample(0);
        expect(false, light.evaluate(2200,false), "enter tunnel");
        expect(true, light.evaluate(5700,false), "tunnel dusk dwell");
        light.sample(22);
        expect(true, light.evaluate(6000,false), "hysteresis deadband");
        light.sample(100);
        expect(true, light.evaluate(6100,false), "start bright dwell");
        expect(false, light.evaluate(9600,false), "exit tunnel after dwell");
        light.reset();
        light.sample(24);
        expect(false, light.evaluate(0, false), "moderately lit starting room");
        light.sample(2);
        expect(false, light.evaluate(100, false), "cover sensor");
        expect(true, light.evaluate(3600, false), "covered sensor switches to night");
        light.sample(17);
        expect(true, light.evaluate(3700, false), "do not switch at intermediate shadow");
        light.sample(24);
        expect(true, light.evaluate(4000, false), "uncover starts day dwell");
        expect(false, light.evaluate(7500, false), "uncover restores day below 40 lux");
        expect(true, DayNightRules.withTunnel(true, false), "bright lamp at night cannot force day");
        expect(true, DayNightRules.withTunnel(false, true), "dark tunnel overrides daytime");
        expect(false, DayNightRules.withTunnel(false, false), "bright exit restores daytime");
        System.out.println("DayNightRulesTest OK");
    }
}
