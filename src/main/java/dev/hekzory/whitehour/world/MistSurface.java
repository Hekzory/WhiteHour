package dev.hekzory.whitehour.world;

/** Build both 64 × 64 textures from the same neighbourhood, including at a map edge. */
public record MistSurface(byte[] heights, byte[] currents) {
    public static final int SIDE = 64;
    // The furthest wind probe still needs one more column to reject narrow ridges.
    public static final int BORDER = ValleyWind.REACH + 1;
    public static final int STRIDE = SIDE + 2 * BORDER;

    public static MistSurface filter(byte[] columns, int windSeed) {
        byte[] heights = columns.clone();
        // Filter ridges one block wide across either axis. Following the
        // top of a handrail would raise vertical bands of mist along a bridge.
        // Leave the exact roof channel untouched, especially above windows.
        for (int row = 1; row < STRIDE - 1; row++) {
            for (int col = 1; col < STRIDE - 1; col++) {
                int i = (row * STRIDE + col) * 4;
                int eastWest = Math.max(heights[i - 4] & 255, heights[i + 4] & 255);
                int northSouth = Math.max(heights[i - 4 * STRIDE] & 255, heights[i + 4 * STRIDE] & 255);
                int top = heights[i] & 255;
                heights[i + 1] = (byte) Math.min(top, Math.min(eastWest, northSouth));
                // Pool along a bank or a wall and gather more deeply in a hollow.
                // Alpha zero marks a column outside the loaded height field.
                if (heights[i + 3] == 0) continue;
                int pool = 127;
                for (int step = -1; step <= 1; step += 2) {
                    pool += bank(heights, i + step * 4, top);
                    pool += bank(heights, i + step * 4 * STRIDE, top);
                }
                heights[i + 3] = (byte) Math.max(heights[i + 3] & 255, pool);
            }
        }
        return new MistSurface(center(heights), ValleyWind.currents(heights, STRIDE, windSeed, BORDER));
    }

    private static byte[] center(byte[] field) {
        byte[] data = new byte[SIDE * SIDE * 4];
        for (int row = 0; row < SIDE; row++) {
            int from = ((row + BORDER) * STRIDE + BORDER) * 4;
            System.arraycopy(field, from, data, row * SIDE * 4, SIDE * 4);
        }
        return data;
    }

    private static int bank(byte[] field, int offset, int top) {
        if (field[offset + 3] == 0) return 0;
        int other = field[offset] & 255;
        return other > top || (other < top && top - other <= 2 && (field[offset + 2] & 255) == 255) ? 32 : 0;
    }
}
