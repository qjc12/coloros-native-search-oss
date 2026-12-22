package io.jieh.searchactions;

public final class SearchNavigationTest {
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }

    public static void main(String[] args) {
        SearchNavigation.Tap gesture = new SearchNavigation.Tap();
        check(!gesture.up(60, 60, 110, 9, 350, 0), "up without down");
        gesture.down(60, 60, 110, 0);
        check(gesture.up(62, 61, 185, 9, 350, 0), "short single tap");
        check(!gesture.up(60, 60, 192, 9, 350, 0), "not twice");
        gesture.down(60, 60, 200, 0);
        gesture.move(71, 60, 9, 0);
        check(!gesture.up(60, 60, 240, 9, 350, 0), "drag out and back");
        gesture.down(60, 60, 250, 0);
        check(!gesture.up(60, 60, 650, 9, 350, 0), "long press");
        gesture.down(60, 60, 660, 0);
        gesture.reset();
        check(!gesture.up(60, 60, 675, 9, 350, 0), "cancel or multiple pointers");
        gesture.down(60, 60, 680, 1);
        check(!gesture.up(60, 60, 690, 9, 350, 2), "wrong pointer");
        check(SearchNavigation.inside(25, 25, 20, 20, 40, 40), "point inside safe box");
        check(!SearchNavigation.inside(40, 25, 20, 20, 40, 40), "exclusive right edge");
        check(!SearchNavigation.inside(25, 41, 20, 20, 40, 40), "below safe box");
        check(!SearchNavigation.inside(Float.NaN, 20, 20, 20, 40, 40), "nonfinite point");
        check(SearchNavigation.trailingSpace(450, 120, 410, 560, 10, true), "blank after last result");
        check(!SearchNavigation.trailingSpace(405, 120, 410, 560, 10, true), "still in last result");
        check(!SearchNavigation.trailingSpace(415, 120, 410, 560, 10, true), "short row edge margin");
        check(!SearchNavigation.trailingSpace(560, 120, 410, 560, 10, true), "keyboard edge");
        check(SearchNavigation.trailingSpace(150, 120, 120, 560, 10, false), "empty list area");
        check(!SearchNavigation.trailingSpace(130, 120, 120, 560, 10, false), "empty list top margin");
        check(SearchNavigation.canInspectChildren(true, false, true, false), "ignore size of transparent wrapper");
        check(!SearchNavigation.canInspectChildren(true, true, true, false), "keep action target");
        check(!SearchNavigation.canInspectChildren(true, false, false, false), "keep painted card");
        check(!SearchNavigation.canInspectChildren(true, false, true, true), "keep transparent card and tab");
        check(!SearchNavigation.canInspectChildren(false, false, true, false), "keep unknown layout");
        check(SearchNavigation.inEditorBand(75, 80, 130, 5), "protect search pill top");
        check(SearchNavigation.inEditorBand(134, 80, 130, 5), "protect search pill bottom");
        check(!SearchNavigation.inEditorBand(136, 80, 130, 5), "allow eligible space below editor");
        check(!SearchNavigation.inEditorBand(95, 130, 80, 5), "invalid band");
        check(SearchNavigation.canCheckTextInk(false, true, false, false), "narrow decorated-width passive title");
        check(!SearchNavigation.canCheckTextInk(true, true, false, false), "preserve interactive text");
        check(!SearchNavigation.canCheckTextInk(false, false, false, false), "preserve painted text card");
        check(!SearchNavigation.canCheckTextInk(false, true, true, false), "preserve label tabs and card root");
        check(!SearchNavigation.canCheckTextInk(false, true, false, true), "preserve compound icon");
        check(SearchNavigation.inTextLine(60, 25, 50, 20, 70, 36, 6), "text ink");
        check(!SearchNavigation.inTextLine(90, 25, 50, 20, 70, 36, 6), "right of title");
        check(!SearchNavigation.inTextLine(60, 45, 50, 20, 70, 36, 6), "gap after line");
        check(SearchNavigation.inTextLine(46, 25, 50, 20, 70, 36, 6), "glyph guards");
        check(SearchNavigation.inTextLine(90, 25, Float.NaN, 20, 70, 36, 6), "uncertain layout protects touch");
        check(SearchNavigation.durationForPreset(0) == 170, "fast keeps previous duration");
        check(SearchNavigation.durationForPreset(1) == 280, "default moderate duration");
        check(SearchNavigation.durationForPreset(2) == 380, "slow preset");
        check(SearchNavigation.durationForPreset(-1) == 280, "invalid preset defaults to moderate");
        System.out.println("PASS 41 search-navigation policy cases");
    }
}
