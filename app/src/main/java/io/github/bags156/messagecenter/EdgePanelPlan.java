package io.github.bags156.messagecenter;

/** Where the side panel's handle and panel go, and what counts as a swipe in. Pure Java for unit tests. */
final class EdgePanelPlan {
    private EdgePanelPlan() {}
    /** The handle's touch area: narrow (it sits on the edge of whatever app is open) and tall enough to find. */
    static final int TOUCH_DP = 22, HEIGHT_DP = 120;
    /** Percent down the screen, by default about a third (clear of the status bar, in thumb reach). */
    static final int DEFAULT_SPOT = 30;
    static int clampSpot(int spot) { return Math.max(5, Math.min(85, spot)); }

    /** The handle's top, for a spot (percent down), kept clear of the status and navigation bars. */
    static int top(int screenHeight, int safeTop, int safeBottom, int handleHeight, int spot) {
        int want = Math.round(screenHeight * clampSpot(spot) / 100f) - handleHeight / 2;
        return Math.max(safeTop, Math.min(screenHeight - safeBottom - handleHeight, want));
    }
    /** The spot (percent down) for where the handle was dragged to. */
    static int spotFor(int top, int handleHeight, int screenHeight) {
        return clampSpot(screenHeight <= 0 ? DEFAULT_SPOT : Math.round((top + handleHeight / 2f) * 100f / screenHeight));
    }
    /** The panel's top: centred on the handle, kept on screen. */
    static int panelTop(int screenHeight, int minTop, int minBottom, int panelHeight, int centerY) {
        return Math.max(minTop, Math.min(screenHeight - minBottom - panelHeight, centerY - panelHeight / 2));
    }
    /** A swipe in from the edge: far enough away from it, and more sideways than up or down. */
    static boolean inward(boolean right, float dx, float dy, float threshold) {
        float in = right ? -dx : dx;
        return in >= threshold && in > Math.abs(dy);
    }
}
