package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.world.WardSystem;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Six radial depth faces per ward, published with four adjacent depths per texel. */
final class WardShadows {
    private static final int SIDE = 16;
    private static final int MAX_LIGHTS = 8;
    private static final int COLUMNS = 4;
    static final int WIDTH = COLUMNS * SIDE;
    static final int HEIGHT = MAX_LIGHTS * 6 / COLUMNS * SIDE;
    private static final Vec3[] RAYS = rays();
    private static final byte[] depths = new byte[WIDTH * HEIGHT];
    private static ClientLevel world;
    private static List<BlockPos> sources = List.of();
    private static int range;
    private static long lastTick;
    private static int cursor;
    private static byte[] previous;
    private static byte[] snapshot;

    private WardShadows() {}

    static void clear() {
        world = null;
        sources = List.of();
        snapshot = previous = null;
    }

    /** Called on the client thread. Never mutate a snapshot the renderer might still be reading. */
    static byte[] capture(ClientLevel level, List<BlockPos> lights, int radius) {
        if (level == null || lights.isEmpty()) {
            clear();
            return null;
        }
        if (lights.size() > MAX_LIGHTS) lights = lights.subList(0, MAX_LIGHTS);
        long tick = level.getGameTime();
        if (level != world || radius != range || !lights.equals(sources)) {
            world = level;
            range = radius;
            sources = List.copyOf(lights);
            Arrays.fill(depths, (byte) 255);
            for (int i = 0; i < sources.size(); i++) trace(i);
            cursor = 0;
        } else {
            // Refresh a stationary lamp every four ticks. A group costs at most one cube per tick.
            if (tick >= lastTick && tick - lastTick < Math.max(1, 4 / sources.size())) return snapshot;
            trace(cursor);
            cursor = (cursor + 1) % sources.size();
        }
        lastTick = tick;
        if (!Arrays.equals(depths, previous)) {
            previous = depths.clone();
            snapshot = pack(depths, sources.size() * 6);
        }
        return snapshot;
    }

    // One texture fetch for a bilinear shadow comparison, including on GL 3.3.
    // Clamp the four taps to their own face at atlas boundaries.
    private static byte[] pack(byte[] input, int tiles) {
        byte[] output = new byte[4 * WIDTH * HEIGHT];
        for (int tile = 0; tile < tiles; tile++) {
            int row = (tile / COLUMNS * WIDTH + tile % COLUMNS) * SIDE;
            for (int y = 0; y < SIDE; y++, row += WIDTH) {
                for (int x = 0; x < SIDE; x++) {
                    int i = row + x;
                    int next = row + Math.min(SIDE - 1, x + 1);
                    int down = y == SIDE - 1 ? 0 : WIDTH;
                    output[i * 4] = input[i];
                    output[i * 4 + 1] = input[next];
                    output[i * 4 + 2] = input[i + down];
                    output[i * 4 + 3] = input[next + down];
                }
            }
        }
        return output;
    }

    private static void trace(int index) {
        BlockPos lamp = sources.get(index);
        Vec3 start = Vec3.atCenterOf(lamp);
        double limit = range * 1.25;
        int ray = 0;
        for (int face = 0; face < 6; face++) {
            int tile = 6 * index + face;
            int offset = (tile / COLUMNS * WIDTH + tile % COLUMNS) * SIDE;
            for (int y = 0; y < SIDE; y++, offset += WIDTH) {
                for (int x = 0; x < SIDE; x++) {
                    Vec3 d = RAYS[ray++];
                    Vec3 end = start.add(d.x * limit, d.y * limit, d.z * limit);
                    double hit = WardSystem.obstructionDistance(world, lamp, end);
                    depths[offset + x] = hit >= limit ? (byte) 255 : (byte) (hit * 255 / limit);
                }
            }
        }
    }

    private static Vec3[] rays() {
        // Match valley.fsh: +X, -X, +Y, -Y, +Z, -Z, with UV from YZ, XZ and XY respectively.
        // Include both endpoints. Adjacent faces must trace the exact same
        // direction at every shared edge and at all three-way corners.
        Vec3[] rays = new Vec3[6 * SIDE * SIDE];
        int i = 0;
        for (int face = 0; face < 6; face++) {
            int sign = face % 2 == 0 ? 1 : -1;
            for (int y = 0; y < SIDE; y++) {
                double v = 2.0 * y / (SIDE - 1) - 1;
                for (int x = 0; x < SIDE; x++) {
                    double u = 2.0 * x / (SIDE - 1) - 1;
                    Vec3 dir = switch (face / 2) {
                        case 0 -> new Vec3(sign, u, v);
                        case 1 -> new Vec3(u, sign, v);
                        default -> new Vec3(u, v, sign);
                    };
                    rays[i++] = dir.normalize();
                }
            }
        }
        return rays;
    }
}
