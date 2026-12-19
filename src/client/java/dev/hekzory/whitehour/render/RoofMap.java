package dev.hekzory.whitehour.render;

import java.util.Arrays;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;

/** Exact shelter roof, mist surface, water mask and pooling factor packed in RGBA. */
record RoofMap(int x, int y, int z, byte[] heights, byte[] columns) {
    static final int SIDE = 64;
    private static final byte[] sampled = new byte[SIDE * SIDE * 4];

    static RoofMap capture(ClientLevel level, BlockPos position, RoofMap last, boolean refresh) {
        // Round to the nearest chunk boundary. Even at the last position
        // before a shift the camera has 24 columns on all sides. The last
        // dew sample at 22.29 blocks still has a full filtering neighbourhood.
        int x = ((position.getX() + 8) & ~15) - SIDE / 2;
        int z = ((position.getZ() + 8) & ~15) - SIDE / 2;
        int y = position.getY() - 128;
        boolean reuse = last != null && x == last.x && z == last.z && Math.abs(y - last.y) < 32;
        if (reuse && !refresh) return last;
        if (reuse) y = last.y;

        // Use the same heightmap as the server's outdoor air test. Never request a chunk.
        Arrays.fill(sampled, (byte) 0);
        for (int dz = 0; dz < SIDE; dz += 16) {
            for (int dx = 0; dx < SIDE; dx += 16) {
                var chunk = level.getChunkSource().getChunkNow((x + dx) >> 4, (z + dz) >> 4);
                var roof = chunk == null ? null : chunk.getHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
                var trees = chunk == null ? null : chunk.getHeightmap(Heightmap.Types.MOTION_BLOCKING);
                for (int row = 0; row < 16; row++) {
                    for (int col = 0; col < 16; col++) {
                        int offset = ((dz + row) * SIDE + dx + col) * 4;
                        int top = roof == null ? y + 255 : roof.getFirstAvailable(col, row);
                        sampled[offset] = sampled[offset + 1] = (byte) Math.clamp(top - y, 0, 255);
                        if (roof == null || top <= y || top >= y + 255) continue;
                        if (top > level.getMinY()) {
                            var section = chunk.getSection(chunk.getSectionIndex(top - 1));
                            if (section.hasFluid() && section.getFluidState(col, (top - 1) & 15, row)
                                    .getType().getFogType() == FogType.WATER) sampled[offset + 2] = (byte) 255;
                        }
                        // Extra moisture under a canopy, even if the terrain is flat.
                        sampled[offset + 3] = (byte) (trees.getFirstAvailable(col, row) > top ? 172 : 127);
                    }
                }
            }
        }
        // Replay the filter only on changes. Never publish the client-thread scratch buffer.
        if (reuse && Arrays.equals(last.columns, sampled)) return last;
        byte[] heights = sampled.clone();
        // Filter ridges one block wide across either axis. Following the
        // top of a handrail would raise vertical bands of mist along a bridge.
        // Leave the exact roof channel untouched, especially above windows.
        for (int row = 1; row < SIDE - 1; row++) {
            for (int col = 1; col < SIDE - 1; col++) {
                int i = (row * SIDE + col) * 4;
                int eastWest = Math.max(heights[i - 4] & 255, heights[i + 4] & 255);
                int northSouth = Math.max(heights[i - 4 * SIDE] & 255, heights[i + 4 * SIDE] & 255);
                int top = heights[i] & 255;
                heights[i + 1] = (byte) Math.min(top, Math.min(eastWest, northSouth));
                // Pool along a bank or a wall and gather more deeply in a hollow.
                // Alpha zero marks a column outside the loaded height field.
                if (heights[i + 3] == 0) continue;
                int pool = 127;
                for (int step = -1; step <= 1; step += 2) {
                    pool += bank(heights, i + step * 4, top);
                    pool += bank(heights, i + step * 4 * SIDE, top);
                }
                heights[i + 3] = (byte) Math.max(heights[i + 3] & 255, pool);
            }
        }
        if (reuse && Arrays.equals(last.heights, heights)) heights = last.heights;
        return new RoofMap(x, y, z, heights, sampled.clone());
    }

    private static int bank(byte[] field, int offset, int top) {
        if (field[offset + 3] == 0) return 0;
        int other = field[offset] & 255;
        return other > top || (other < top && top - other <= 2 && field[offset + 2] != 0) ? 32 : 0;
    }
}
