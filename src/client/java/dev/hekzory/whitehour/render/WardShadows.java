package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.world.ShadowSamples;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Six radial depth faces per ward, published with four adjacent depths per texel. */
final class WardShadows {
    private static final int SIDE = 16;
    static final int MAX_LIGHTS = 8;
    private static final int COLUMNS = 4;
    static final int WIDTH = COLUMNS * SIDE;
    static final int HEIGHT = MAX_LIGHTS * 6 / COLUMNS * SIDE;
    private static final Ray[] RAYS = rays();
    private static ClientLevel world;
    private static List<BlockPos> sources = List.of();
    private static Cube[] cubes;
    private static long[] checked;
    private static int range;
    private static long lastTick;
    record Snapshot(byte[] depths, int[] supports) {}
    private static final Snapshot EMPTY = new Snapshot(null, new int[0]);
    private static Snapshot snapshot;

    private WardShadows() {}

    // A post can hide the wick while leaving most of its volume in view.
    // The server's visible wards always have priority, including for the gauge.
    // Use spare shadow slots only for nearby, loaded, charged lantern blocks.
    static List<BlockPos> fields(List<BlockPos> visible, List<BlockPos> nearby) {
        if (nearby.isEmpty() || visible.size() >= MAX_LIGHTS) return visible;
        var fields = new ArrayList<>(visible);
        for (var lamp : nearby) {
            if (!fields.contains(lamp)) fields.add(lamp);
            if (fields.size() == MAX_LIGHTS) break;
        }
        return List.copyOf(fields);
    }

    static void clear() {
        world = null;
        sources = List.of();
        cubes = null;
        checked = null;
        snapshot = null;
    }

    /** Called on the client thread. Never mutate a snapshot the renderer might still be reading. */
    static Snapshot capture(ClientLevel level, List<BlockPos> lights, int radius) {
        if (level == null || lights.isEmpty()) {
            clear();
            return EMPTY;
        }
        if (lights.size() > MAX_LIGHTS) lights = lights.subList(0, MAX_LIGHTS);
        long tick = level.getGameTime();
        boolean reuse = level == world && radius == range && tick >= lastTick;
        boolean changed = !reuse || !lights.equals(sources);
        if (changed) {
            Cube[] next = new Cube[lights.size()];
            long[] times = new long[next.length];
            boolean retained = false;
            for (int i = 0; i < next.length; i++) {
                BlockPos pos = lights.get(i);
                int old = reuse ? sources.indexOf(pos) : -1;
                if (old < 0) {
                    next[i] = new Cube(pos, radius * 1.25);
                    next[i].refresh(level);
                    times[i] = tick;
                } else {
                    next[i] = cubes[old];
                    times[i] = checked[old];
                    retained = true;
                }
            }
            if (!retained) lastTick = tick;
            world = level;
            range = radius;
            cubes = next;
            checked = times;
            sources = List.copyOf(lights);
        }
        int due = oldestDue(checked, lastTick, tick);
        if (due >= 0) {
            changed |= cubes[due].refresh(level);
            checked[due] = lastTick = tick;
        }
        if (changed) {
            int[] supports = new int[cubes.length];
            for (int i = 0; i < cubes.length; i++) supports[i] = cubes[i].samples.supportDirection();
            snapshot = new Snapshot(pack(), supports);
        }
        return snapshot;
    }

    // Preserve the ordinary cadence even with a new neighbour every tick.
    // At most seven older lamps can precede any retained source.
    static int oldestDue(long[] checked, long lastTick, long tick) {
        if (tick <= lastTick) return -1;
        int oldest = 0;
        for (int i = 1; i < checked.length; i++) {
            if (checked[i] < checked[oldest]) oldest = i;
        }
        // Shrinking the group must not add another four ticks to an old lamp's wait.
        return tick - lastTick >= 4 / checked.length || tick - checked[oldest] >= 4 ? oldest : -1;
    }

    // One texture fetch for a bilinear shadow comparison, including on GL 3.3.
    // Clamp the four taps to their own face at atlas boundaries.
    private static byte[] pack() {
        byte[] output = new byte[4 * WIDTH * HEIGHT];
        for (int tile = 0; tile < cubes.length * 6; tile++) {
            byte[] input = cubes[tile / 6].depths;
            int row = (tile / COLUMNS * WIDTH + tile % COLUMNS) * SIDE;
            for (int y = 0; y < SIDE; y++, row += WIDTH) {
                for (int x = 0; x < SIDE; x++) {
                    int i = (tile % 6 * SIDE + y) * SIDE + x;
                    int next = x == SIDE - 1 ? i : i + 1;
                    int down = y == SIDE - 1 ? 0 : SIDE;
                    int pixel = (row + x) * 4;
                    output[pixel] = input[i];
                    output[pixel + 1] = input[next];
                    output[pixel + 2] = input[i + down];
                    output[pixel + 3] = input[next + down];
                }
            }
        }
        return output;
    }

    private static final class Cube {
        private final ShadowSamples samples;
        private final Vec3 start;
        private final double limit;
        private final byte[] depths = new byte[RAYS.length];

        Cube(BlockPos lamp, double limit) {
            samples = new ShadowSamples(lamp, limit);
            start = Vec3.atCenterOf(lamp);
            this.limit = limit;
        }

        boolean refresh(ClientLevel level) {
            int priorSupport = samples.supportDirection();
            var distance = samples.refresh(level);
            boolean changed = priorSupport != samples.supportDirection();
            if (distance == null) return changed;
            for (int i = 0; i < RAYS.length; i++) {
                Ray ray = RAYS[i];
                byte depth;
                if (ray.first == i) {
                    Vec3 d = ray.direction;
                    double hit = distance.applyAsDouble(start.add(d.x * limit, d.y * limit, d.z * limit));
                    depth = hit >= limit ? (byte) 255 : (byte) (hit * 255 / limit);
                } else {
                    depth = depths[ray.first];
                }
                changed |= depth != depths[i];
                depths[i] = depth;
            }
            return changed;
        }
    }

    private record Ray(Vec3 direction, int first) {}

    private static Ray[] rays() {
        // Match valley.fsh: +X, -X, +Y, -Y, +Z, -Z, with UV from YZ, XZ and XY respectively.
        // Include both endpoints but share the exact same ray across face edges and corners.
        Ray[] rays = new Ray[6 * SIDE * SIDE];
        var first = new HashMap<Vec3, Integer>();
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
                    Integer earlier = first.putIfAbsent(dir, i);
                    rays[i] = new Ray(dir.normalize(), earlier == null ? i : earlier);
                    i++;
                }
            }
        }
        return rays;
    }
}
