package dev.hekzory.whitehour.render;

import java.util.Arrays;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;

/** Exact shelter roof, mist surface, water mask and pooling factor packed in RGBA. */
record RoofMap(int x, int y, int z, byte[] heights) {
    static final int SIDE = 64;

    static RoofMap capture(ClientLevel level, BlockPos position, RoofMap last, boolean refresh) {
        int x = (position.getX() & ~15) - 16;
        int z = (position.getZ() & ~15) - 16;
        int y = position.getY() - 128;
        boolean reuse = last != null && x == last.x && z == last.z && Math.abs(y - last.y) < 32;
        if (reuse && !refresh) return last;
        if (reuse) y = last.y;

        // Use the same heightmap as the server's outdoor air test. Never request a chunk.
        var probe = new BlockPos.MutableBlockPos();
        byte[] heights = new byte[SIDE * SIDE * 4];
        for (int dz = 0; dz < SIDE; dz += 16) {
            for (int dx = 0; dx < SIDE; dx += 16) {
                var chunk = level.getChunkSource().getChunkNow((x + dx) >> 4, (z + dz) >> 4);
                var roof = chunk == null ? null : chunk.getHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
                var trees = chunk == null ? null : chunk.getHeightmap(Heightmap.Types.MOTION_BLOCKING);
                for (int row = 0; row < 16; row++) {
                    for (int col = 0; col < 16; col++) {
                        int offset = ((dz + row) * SIDE + dx + col) * 4;
                        int top = roof == null ? y + 255 : roof.getFirstAvailable(col, row);
                        heights[offset] = heights[offset + 1] = (byte) Math.clamp(top - y, 0, 255);
                        if (roof == null || top <= y || top >= y + 255) continue;
                        probe.set(x + dx + col, top - 1, z + dz + row);
                        if (chunk.getFluidState(probe).getType().getFogType() == FogType.WATER) {
                            heights[offset + 2] = (byte) 255;
                        }
                        // Extra moisture under a canopy, even if the terrain is flat.
                        heights[offset + 3] = (byte) (trees.getFirstAvailable(col, row) > top ? 172 : 127);
                    }
                }
            }
        }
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
        return reuse && Arrays.equals(last.heights, heights) ? last : new RoofMap(x, y, z, heights);
    }

    private static int bank(byte[] field, int offset, int top) {
        if (field[offset + 3] == 0) return 0;
        int other = field[offset] & 255;
        return other > top || (other < top && top - other <= 2 && field[offset + 2] != 0) ? 32 : 0;
    }
}
