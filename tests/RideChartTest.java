package it.antoniogiudice.ktm690dash;

public final class RideChartTest {
    public static void main(String[] args) {
        RideChart.Recorder recorder = new RideChart.Recorder();
        recorder.sample(100, 0.0, 1000.0, 20.0);
        recorder.sample(500, 4.0, 1430.0, 37.0);
        recorder.sample(900, 0.0, 1000.0, 30.0);
        recorder.sample(1600, 43.0, 4800.0, null);
        recorder.sample(1690, null, null, null);
        recorder.sample(4400, 20.0, 2600.0, 40.0);
        RideChart chart = recorder.snapshot();
        if (chart.points.size() != 4) throw new AssertionError("rate, start, explicit loss");
        if (chart.points.get(0).ms != 0 || chart.points.get(0).speed != 4) throw new AssertionError("start at roll");
        if (chart.points.get(2).speed != null) throw new AssertionError("explicit loss flag");
        if (!RideChart.connects(chart.points.get(0), chart.points.get(1), 0)) throw new AssertionError("speed continuity");
        if (RideChart.connects(chart.points.get(0), chart.points.get(1), 2)) throw new AssertionError("no coolant bridge");
        if (RideChart.connects(chart.points.get(1), chart.points.get(3), 0)) throw new AssertionError("no speed bridge");
        if (chart.nearest(2500) != null || chart.nearest(1190).speed != null) throw new AssertionError("cursor gap");
        RideChart restored = RideChart.decode(chart.encode());
        if (!chart.encode().equals(restored.encode())) throw new AssertionError("round trip");
        if (chart.distanceAt(0).km != 0 || chart.distanceAt(1100).km <= 0
                || chart.distanceAt(550).km >= chart.distanceAt(1100).km)
            throw new AssertionError("distance over available samples");
        if (chart.distanceAt(1190) != null || chart.distanceAt(2500) != null
                || !chart.distanceAt(3900).partial
                || chart.distanceAt(3900).km != chart.distanceAt(1100).km)
            throw new AssertionError("partial distance does not bridge gap");
        if (restored.distanceAt(3900) == null || !restored.distanceAt(3900).partial
                || Math.abs(restored.distanceAt(3900).km - chart.distanceAt(3900).km) > .0005)
            throw new AssertionError("distance persistence to metre");
        if (RideChart.decode("0,12,2000,56\n1000,13,2100,57").distanceAt(500) != null)
            throw new AssertionError("older ride without distance remains readable");
        if (!RideChart.decode("0,12,2000,56\n0,12,2000,56").points.isEmpty()) throw new AssertionError("corruption");
        if (!RideChart.decode("x").points.isEmpty()) throw new AssertionError("corruption");
        for (int i = 1; i <= 23000; i++) recorder.sample(10000L + i * 1000L, 28.0, 2120.0, 76.0);
        if (recorder.snapshot().points.size() != 21600 || recorder.snapshot().points.get(0).ms <= 0)
            throw new AssertionError("bounded storage");
        RideChart demo = RideChart.demo();
        if (demo.nearest(95_000) != null || demo.nearest(118_000).coolant == null)
            throw new AssertionError("demo gap and recovery");
        if (demo.distanceAt(95_000) != null || demo.distanceAt(60_000).partial
                || !demo.distanceAt(118_000).partial)
            throw new AssertionError("demo distance");
        System.out.println("RideChartTest OK");
    }
}
