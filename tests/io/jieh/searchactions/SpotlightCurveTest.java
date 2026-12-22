package io.jieh.searchactions;

public final class SpotlightCurveTest {
    private static void near(float actual, float expected) {
        if (Math.abs(actual - expected) > .0001f) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        near(SpotlightCurve.exitDuration(170, true), 260);
        near(SpotlightCurve.exitDuration(170, false), 170);
        near(SpotlightCurve.exitDuration(280, true), 280);
        near(SpotlightCurve.exitDuration(380, true), 380);
        if (!SpotlightCurve.waitForIme(430, 280, true)
                || SpotlightCurve.waitForIme(430, 280, false)
                || SpotlightCurve.waitForIme(430, 430, true)
                || SpotlightCurve.waitForIme(0, 0, true))
            throw new AssertionError("Keyboard handoff must be bounded and skip a hidden IME");
        near(SpotlightCurve.unit(-1f), 0f);
        near(SpotlightCurve.unit(2f), 1f);
        near(SpotlightCurve.travel(0f), 0f);
        near(SpotlightCurve.travel(1f), 1f);
        near(SpotlightCurve.opacity(0f), 1f);
        near(SpotlightCurve.opacity(1f), .16f);
        float lastTravel = 0f, lastAlpha = 1f;
        for (int i = 1; i <= 240; i++) {
            float progress = i / 240f;
            float travel = SpotlightCurve.travel(progress), alpha = SpotlightCurve.opacity(progress);
            if (travel < lastTravel || alpha > lastAlpha || alpha < .159f)
                throw new AssertionError("Motion reversed or faded before handoff at " + progress);
            lastTravel = travel;
            lastAlpha = alpha;
        }
        if (SpotlightCurve.travel(.50f) < .70f || SpotlightCurve.opacity(.50f) < .87f)
            throw new AssertionError("Expected motion to lead the fade");
        System.out.println("PASS Spotlight exit timing and 240 sampled frames");
    }
}
