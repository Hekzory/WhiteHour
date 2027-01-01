package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.MistSurface;
import java.util.Arrays;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;

import static dev.hekzory.whitehour.world.MistSurface.BORDER;
import static dev.hekzory.whitehour.world.MistSurface.STRIDE;

/** Exact shelter roof, mist surface, water mask and pooling factor packed in RGBA. */
record RoofMap(int x, int y, int z, byte[] heights, byte[] columns, int windSeed, byte[] currents,
               FieldFrame.Continuity continuity) {
    static final int SIDE = MistSurface.SIDE;
    private static final byte[] sampled = new byte[STRIDE * STRIDE * 4];

    // A conservative rectangle in texture coordinates, including both ends.
    // Every column in it is covered at least up to the same height.
    record Cover(int left, int near, int right, int far, int top) {}

    Cover cover(double eyeX, double eyeY, double eyeZ) {
        int cx = (int) Math.floor(eyeX - x), cz = (int) Math.floor(eyeZ - z);
        if (cx < 0 || cx >= SIDE || cz < 0 || cz >= SIDE) return null;
        int top = Math.min(height(cx, cz), (int) Math.floor(eyeY - y) + 2);
        if (eyeY - y >= top - 0.16) return null;
        int left = cx, right = cx, near = cz, far = cz;
        while (left > 0 && height(left - 1, cz) >= top) left--;
        while (right + 1 < SIDE && height(right + 1, cz) >= top) right++;
        while (near > 0 && covered(left, right, near - 1, top)) near--;
        while (far + 1 < SIDE && covered(left, right, far + 1, top)) far++;
        return new Cover(left, near, right, far, top);
    }

    private int height(int col, int row) {
        return heights[(row * SIDE + col) * 4] & 255;
    }

    private boolean covered(int left, int right, int row, int top) {
        for (int col = left; col <= right; col++) if (height(col, row) < top) return false;
        return true;
    }

    static RoofMap capture(ClientLevel level, BlockPos position, RoofMap last, boolean refresh) {
        // Round to the nearest chunk boundary. Even at the last position
        // before a shift the camera has 24 columns on all sides. The last
        // dew sample at 22.29 blocks still has a full filtering neighbourhood.
        int x = ((position.getX() + 8) & ~15) - SIDE / 2;
        int z = ((position.getZ() + 8) & ~15) - SIDE / 2;
        int y = position.getY() - 128;
        // Preserve the vertical encoding across a horizontal chunk boundary,
        // even when a step or jump coincides with the shift.
        if (last != null && Math.abs(y - last.y) < 32) y = last.y;
        int windSeed = ClientFog.windSeed();
        if (last != null && x == last.x && y == last.y && z == last.z && last.windSeed == windSeed && !refresh) return last;

        // Use the same heightmap as the server's outdoor air test. Never request a chunk.
        Arrays.fill(sampled, (byte) 0);
        var cursor = new BlockPos.MutableBlockPos();
        // Include only the needed strip of each neighbouring chunk.
        for (int dz = -16; dz <= SIDE; dz += 16) {
            for (int dx = -16; dx <= SIDE; dx += 16) {
                var chunk = level.getChunkSource().getChunkNow((x + dx) >> 4, (z + dz) >> 4);
                var roof = chunk == null ? null : chunk.getHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
                var trees = chunk == null ? null : chunk.getHeightmap(Heightmap.Types.MOTION_BLOCKING);
                int minX = Math.max(0, -BORDER - dx), maxX = Math.min(16, SIDE + BORDER - dx);
                int minZ = Math.max(0, -BORDER - dz), maxZ = Math.min(16, SIDE + BORDER - dz);
                for (int row = minZ; row < maxZ; row++) {
                    for (int col = minX; col < maxX; col++) {
                        int offset = ((dz + row + BORDER) * STRIDE + dx + col + BORDER) * 4;
                        int top = roof == null ? y + 255 : roof.getFirstAvailable(col, row);
                        sampled[offset] = sampled[offset + 1] = (byte) Math.clamp(top - y, 0, 255);
                        if (roof == null || top <= y || top >= y + 255) continue;
                        if (top > level.getMinY()) {
                            sampled[offset + 2] = water(chunk, cursor, x + dx + col, top, z + dz + row);
                        }
                        // Extra moisture under a canopy, even if the terrain is flat.
                        sampled[offset + 3] = (byte) (trees.getFirstAvailable(col, row) > top ? 172 : 127);
                    }
                }
            }
        }
        return filtered(x, y, z, windSeed, sampled, last);
    }

    static RoofMap filtered(int x, int y, int z, int windSeed, byte[] sampled, RoofMap last) {
        // Replay the filter only on changes. Never publish the client-thread scratch buffer.
        boolean reuse = last != null && x == last.x && y == last.y && z == last.z;
        boolean same = reuse && Arrays.equals(last.columns, sampled);
        if (same && last.windSeed == windSeed) return last;
        var field = MistSurface.filter(sampled, windSeed);
        byte[] heights = reuse && Arrays.equals(last.heights, field.heights()) ? last.heights : field.heights();
        byte[] flow = reuse && Arrays.equals(last.currents, field.currents()) ? last.currents : field.currents();
        boolean continuous = last != null && last.y == y && last.windSeed == windSeed
                && last.agrees(x - last.x, z - last.z, heights, flow);
        return new RoofMap(x, y, z, heights, same ? last.columns : sampled.clone(), windSeed, flow,
                continuous ? last.continuity : new FieldFrame.Continuity());
    }

    // Only on a chunk shift. Compare the filtered world-space overlap so a
    // change just outside either texture that bends the wind still invalidates it.
    private boolean agrees(int dx, int dz, byte[] nextHeights, byte[] nextCurrents) {
        if (dx == 0 && dz == 0) return heights == nextHeights && currents == nextCurrents;
        if (Math.abs(dx) > 16 || Math.abs(dz) > 16) return false;
        int length = 4 * (SIDE - Math.abs(dx));
        for (int row = Math.max(0, dz); row < SIDE + Math.min(0, dz); row++) {
            int from = 4 * (row * SIDE + Math.max(0, dx));
            int to = from - 4 * (dz * SIDE + dx);
            if (!Arrays.equals(heights, from, from + length, nextHeights, to, to + length)
                    || !Arrays.equals(currents, from, from + length, nextCurrents, to, to + length)) return false;
        }
        return true;
    }

    // Blue is 255 for open water, 0 for land or a short distance down to
    // water beneath a deck. Ignore solid banks and spaces with no headroom.
    private static byte water(LevelChunk chunk, BlockPos.MutableBlockPos cursor, int x, int top, int z) {
        int high = chunk.getSectionIndex(top - 1);
        int low = chunk.getSectionIndex(Math.max(top - 11, chunk.getMinY()));
        if (!chunk.getSection(high).hasFluid() && (high == low || !chunk.getSection(low).hasFluid())) return 0;
        int air = 0;
        for (int d = 0; d <= 10 && top - d > chunk.getMinY(); d++) {
            cursor.set(x, top - d - 1, z);
            var state = chunk.getBlockState(cursor);
            if (state.isAir()) {
                air++;
            } else if (state.getFluidState().getType().getFogType() == FogType.WATER) {
                return d == 0 ? (byte) 255 : air >= 2 ? (byte) d : 0;
            } else if (air > 0 || d >= 2) break;
        }
        return 0;
    }
}
