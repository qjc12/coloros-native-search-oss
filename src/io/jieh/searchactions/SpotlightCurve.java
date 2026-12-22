package io.jieh.searchactions;

/** Pure timing for the optional, search-content-only exit. */
final class SpotlightCurve {
    private SpotlightCurve() {}

    static int exitDuration(int configuredMs, boolean imeOpen) {
        // Do not finish the search window before the keyboard has time to slide out.
        return imeOpen ? Math.max(260, configuredMs) : configuredMs;
    }

    static boolean waitForIme(long deadline, long now, boolean stillVisible) {
        return stillVisible && deadline > now;
    }

    static float unit(float t) { return Math.max(0f, Math.min(1f, t)); }

    static float travel(float normalizedTime) {
        float remaining = 1f - normalizedTime;
        return 1f - remaining * remaining;
    }

    static float opacity(float normalizedTime) {
        // Keep some content visible until the activity hands off to the desktop.
        // Accelerate through the fade rather than holding a nearly empty frame.
        float t = normalizedTime;
        return 1f - .84f * t * t * t;
    }
}
