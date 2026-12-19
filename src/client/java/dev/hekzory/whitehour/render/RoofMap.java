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
record RoofMap(int x, int y, int z, byte[] heights, byte[] columns, int windSeed, byte[] currents) {
    static final int SIDE = MistSurface.SIDE;
    private static final byte[] sampled = new byte[STRIDE * STRIDE * 4];

    static RoofMap capture(ClientLevel level, BlockPos position, RoofMap last, boolean refresh) {
        // Round to the nearest chunk boundary. Even at the last position
        // before a shift the camera has 24 columns on all sides. The last
        // dew sample at 22.29 blocks still has a full filtering neighbourhood.
        int x = ((position.getX() + 8) & ~15) - SIDE / 2;
        int z = ((position.getZ() + 8) & ~15) - SIDE / 2;
        int y = position.getY() - 128;
        boolean reuse = last != null && x == last.x && z == last.z && Math.abs(y - last.y) < 32;
        int windSeed = ClientFog.windSeed();
        if (reuse && last.windSeed == windSeed && !refresh) return last;
        if (reuse) y = last.y;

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
        // Replay the filter only on changes. Never publish the client-thread scratch buffer.
        boolean same = reuse && Arrays.equals(last.columns, sampled);
        if (same && last.windSeed == windSeed) return last;
        var field = MistSurface.filter(sampled, windSeed);
        byte[] heights = reuse && Arrays.equals(last.heights, field.heights()) ? last.heights : field.heights();
        byte[] flow = reuse && Arrays.equals(last.currents, field.currents()) ? last.currents : field.currents();
        return new RoofMap(x, y, z, heights, same ? last.columns : sampled.clone(), windSeed, flow);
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
