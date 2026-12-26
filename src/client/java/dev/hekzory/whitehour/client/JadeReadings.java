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

    static int avoid(int x, int y, int w, int h, int screenHeight) {
        if (visible == null || x + w <= visible.left || x >= visible.right
                || y + h <= visible.top || y >= visible.bottom) return y;
        int below = (int) Math.ceil(visible.bottom) + 4;
        return below + h <= screenHeight - 78 ? below : y;
    }

    public static void clear() {
        drawn = visible = null;
    }
}
