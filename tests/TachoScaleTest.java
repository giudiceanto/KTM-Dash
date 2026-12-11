package it.antoniogiudice.ktm690dash;

public final class TachoScaleTest {
    public static void main(String[] args) {
        if (TachoScale.MAX_MARK != 10 || TachoScale.DEFAULT_SEGMENTS != 40
                || TachoScale.fill(8000) != .8 || TachoScale.fill(9000) != .9
                || TachoScale.fill(10000) != 1 || TachoScale.fill(12000) != 1
                || TachoScale.fill(-1) != 0 || TachoScale.isRedMark(7)
                || !TachoScale.isRedMark(8) || !TachoScale.isRedMark(10))
            throw new AssertionError("incorrect RPM scale");
        for (int i = 0; i < 40; i++)
            if (TachoScale.isRedSegment(i, 40) != (i >= 32))
                throw new AssertionError("incorrect red-zone boundary: " + i);
        System.out.println("PASS: tachometer 0-10000 RPM, red starts at 8000 RPM");
    }
}
