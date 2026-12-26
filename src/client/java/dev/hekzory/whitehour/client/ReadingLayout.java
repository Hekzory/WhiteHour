package dev.hekzory.whitehour.client;

/** All coordinates are scaled GUI pixels. Keep the centre and the lower HUD clear. */
record ReadingLayout(int x, int y, int pinX, int pinY) {
    private static final int EDGE = 8;
    private static final int GAP = 12;

    static int lineWidth(int screen) {
        return Math.min(180, Math.max(60, screen / 2 - 38));
    }

    static ReadingLayout corner(int height, int h, boolean minimap) {
        int y = minimap ? Math.min(104, height / 2 - h - GAP) : EDGE;
        return new ReadingLayout(EDGE, Math.max(EDGE, y), -1, -1);
    }

    static ReadingLayout hand(int width, int height, int w, int h, boolean right) {
        int inset = Math.max(EDGE, width / 16);
        int x = right ? width - inset - w : inset;
        int pin = right ? width * 4 / 5 : width / 5;
        int y = height / 2 - h - GAP;
        if (w + inset + GAP > width / 2 || y < EDGE) return null;
        return new ReadingLayout(x, y, Math.clamp(pin, x + 4, x + w - 4), height / 2 - 2);
    }

    static ReadingLayout target(int width, int height, int w, int h, int px, int py, int radius) {
        // A block under the crosshair can straddle its centre as the camera bobs.
        int dir = px < width / 2 - (radius >= GAP ? GAP : 0) ? -1 : 1;
        int pin = px + dir * radius;
        if (radius >= GAP && dir > 0) pin = Math.max(pin, width / 2 + GAP);
        int x = dir > 0 ? pin + GAP : pin - GAP - w;
        int y = py - h / 2;
        if (x < EDGE || x + w > width - EDGE || y < EDGE || py < EDGE
                || y + h > height - 78 || (long) (pin - width / 2) * dir < GAP) return null;
        return new ReadingLayout(x, y, pin, py);
    }
}
