package io.jieh.searchactions;

/** Reconstructs the stock viewport from a measurement made with our last margin. */
final class RailSpace {
    private RailSpace() {}

    static int headerShift(int stockTop, int headerHeight, int railTop,
                           int gap, int minimumResults) {
        if (headerHeight <= 0) return 0;
        int shift = railTop - gap - headerHeight - stockTop;
        return shift >= minimumResults ? shift : 0;
    }

    static int railMarginAboveHeader(int base, int headerHeight, int drop, int gap) {
        return base + Math.max(0, headerHeight + gap - drop);
    }

    static int cornerBottom(int normal, int keyboardTop, int rootBottom, int overlap) {
        return Math.max(normal, Math.min(rootBottom, keyboardTop + Math.max(0, overlap)));
    }

    static boolean overlapsViewport(int left, int top, int right, int bottom, int width, int height) {
        return width > 0 && height > 0 && left < right && top < bottom
                && right > 0 && bottom > 0 && left < width && top < height;
    }

    static int scrollTail(int originalPadding, int overlap) {
        return Math.max(originalPadding, overlap);
    }

    static int bottomMargin(int top, int height, int original, int applied,
                            int safeBottom, int minimumContent) {
        if (height <= 0 || applied < original) return -1;
        int stockHeight = height + applied - original;
        int reserve = Math.max(0, top + stockHeight - safeBottom);
        return stockHeight - reserve < minimumContent ? -1 : original + reserve;
    }
}
