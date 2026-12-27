package dev.hekzory.whitehour.client;

import net.minecraft.core.BlockPos;

/** White Hour's HUD runs before Jade, so use the most recent completed HUD pass. */
public final class JadeReadings {
    private record Tooltip(BlockPos instrument, float left, float top, float right, float bottom) {}

    private static Tooltip drawn;
    private static Tooltip visible;

    private JadeReadings() {}

    public static void drawn(BlockPos instrument, float left, float top, float right, float bottom) {
        drawn = new Tooltip(instrument, left, top, right, bottom);
    }

    static void beginFrame() {
        visible = drawn;
        drawn = null;
    }

    static boolean visible(BlockPos pos) {
        return visible != null && pos != null && pos.equals(visible.instrument);
    }

    static ReadingLayout place(ReadingLayout anchor, int width, int height, int w, int h, boolean minimap) {
        var corner = ReadingLayout.corner(height, h, minimap);
        var best = anchor == null ? corner : anchor;
        if (visible == null) return best;
        float overlap = overlap(best.x(), best.y(), w, h);
        if (overlap == 0) return best;

        // Fall back to an unpinned card. Keep clear of the hotbar and the crosshair.
        int below = (int) Math.ceil(visible.bottom) + 4;
        int above = (int) Math.floor(visible.top) - h - 4;
        int right = width - corner.x() - w;
        int lastRow = height - 78 - h;
        // Prefer the usual padding. If neither side fits, try the very last safe row.
        for (int side = 0; side < 4; side++) {
            int x = side % 2 == 0 ? corner.x() : right;
            for (int y : side < 2 ? new int[]{corner.y(), below, above} : new int[]{lastRow}) {
                if (x < corner.x() || y < corner.y() || y > lastRow) continue;
                if (x < width / 2 + 12 && x + w > width / 2 - 12
                        && y < height / 2 + 12 && y + h > height / 2 - 12) continue;
                float area = overlap(x, y, w, h);
                if (area < overlap) {
                    best = new ReadingLayout(x, y, -1, -1);
                    if (area == 0) return best;
                    overlap = area;
                }
            }
        }
        return best;
    }

    private static float overlap(int x, int y, int w, int h) {
        return Math.max(0, Math.min(x + w, visible.right) - Math.max(x, visible.left))
                * Math.max(0, Math.min(y + h, visible.bottom) - Math.max(y, visible.top));
    }

    public static void clear() {
        drawn = visible = null;
    }
}
