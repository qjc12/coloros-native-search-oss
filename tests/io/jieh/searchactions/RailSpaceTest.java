package io.jieh.searchactions;

public final class RailSpaceTest {
    private static void eq(int got, int expected) {
        if (got != expected) throw new AssertionError(got + " != " + expected);
    }
    public static void main(String[] args) {
        eq(RailSpace.bottomMargin(100, 500, 12, 12, 540, 72), 72);
        eq(RailSpace.bottomMargin(100, 440, 12, 72, 540, 72), 72);
        eq(RailSpace.bottomMargin(100, 440, 12, 72, 510, 72), 102);
        eq(RailSpace.bottomMargin(100, 440, 12, 72, 580, 72), 32);
        eq(RailSpace.bottomMargin(100, 440, 12, 72, 630, 72), 12);
        eq(RailSpace.bottomMargin(100, 800, 8, 8, 540, 72), 368);
        eq(RailSpace.bottomMargin(500, 240, 8, 8, 545, 72), -1);
        eq(RailSpace.bottomMargin(100, 0, 0, 0, 540, 72), -1);
        eq(RailSpace.bottomMargin(180, 360, 12, 72, 540, 72), 72);
        eq(RailSpace.headerShift(56, 56, 540, 5, 112), 423);
        eq(RailSpace.headerShift(56, 56, 205, 5, 112), 0);
        eq(RailSpace.headerShift(56, 0, 540, 5, 112), 0);
        eq(RailSpace.headerShift(56, 56, 229, 5, 112), 112);
        eq(RailSpace.railMarginAboveHeader(8, 56, 5, 5), 64);
        eq(RailSpace.railMarginAboveHeader(344, 56, 5, 5), 400);
        eq(RailSpace.headerShift(56, 56, 590, 0, 112), 478);
        eq(RailSpace.scrollTail(8, 58), 58);
        eq(RailSpace.scrollTail(64, 58), 64);
        eq(RailSpace.scrollTail(8, -1), 8);
        if (!RailSpace.overlapsViewport(12, 300, 350, 360, 390, 340)) throw new AssertionError();
        if (RailSpace.overlapsViewport(12, 340, 350, 400, 390, 340)) throw new AssertionError();
        if (RailSpace.overlapsViewport(12, 300, 12, 360, 390, 340)) throw new AssertionError();
        eq(RailSpace.cornerBottom(600, 602, 800, 18), 620);
        eq(RailSpace.cornerBottom(600, 602, 605, 18), 605);
        eq(RailSpace.cornerBottom(600, 602, 600, 18), 600);
        System.out.println("PASS 25 keyboard rail, capsule and corner geometry checks");
    }
}
