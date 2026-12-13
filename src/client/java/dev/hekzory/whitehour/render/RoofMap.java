package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.levelgen.Heightmap;

/** Snapshot for drawing outdoor fog through windows while keeping indoor sightlines clear. */
record RoofMap(int x, int y, int z, byte[] heights) {
    static final int SIDE = 64;
    private static volatile RoofMap current;

    static RoofMap current() {
        return current;
    }

    static void tick(Minecraft client) {
        var level = client.level;
        if (level == null || client.player == null || !ClientFog.sheltered() || ClientFog.strength() <= 0) {
            current = null;
            return;
        }
        var position = client.player.blockPosition();
        int x = (position.getX() & ~15) - 16;
        int z = (position.getZ() & ~15) - 16;
        int y = position.getY() - 128;
        RoofMap last = current;
        if (last != null && x == last.x && z == last.z && Math.abs(y - last.y) < 32
                && level.getGameTime() % 10 != 0) return;

        // Use the same heightmap as the server's outdoor air test. Never request a chunk.
        byte[] heights = new byte[SIDE * SIDE];
        for (int dz = 0; dz < SIDE; dz += 16) {
            for (int dx = 0; dx < SIDE; dx += 16) {
                var chunk = level.getChunkSource().getChunkNow((x + dx) >> 4, (z + dz) >> 4);
                var roof = chunk == null ? null : chunk.getHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
                for (int row = 0; row < 16; row++) {
                    for (int col = 0; col < 16; col++) {
                        int height = roof == null ? 255 : roof.getFirstAvailable(col, row) - y;
                        heights[(dz + row) * SIDE + dx + col] = (byte) Math.clamp(height, 0, 255);
                    }
                }
            }
        }
        current = new RoofMap(x, y, z, heights);
    }
}
