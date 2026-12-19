package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.MistPattern;
import net.minecraft.world.phys.Vec3;

/** Both cascades share an origin. Moving it shifts each by an integer number of cells. */
record FieldFrame(int x, int y, int z, long tick, MistPattern pattern, int seed, byte[] heights, byte[] currents) {
    static FieldFrame at(Vec3 eye, long tick, MistPattern pattern, int seed, byte[] heights, byte[] currents) {
        return new FieldFrame(snap(eye.x, 4), snap(eye.y, 2), snap(eye.z, 4), tick, pattern, seed, heights, currents);
    }

    private static int snap(double value, int stride) {
        return (int) Math.floor(value / stride + 0.5) * stride;
    }

    // The terrain arrays are immutable snapshots. A changed roof, world or
    // wind invalidates the transport, as do clock jumps and camera cuts.
    int elapsed(FieldFrame before) {
        if (before == null || pattern != before.pattern || seed != before.seed
                || heights != before.heights || currents != before.currents
                || Math.abs(x - before.x) > 4 || Math.abs(z - before.z) > 4
                || Math.abs(y - before.y) > 2) return 0;
        long ticks = tick - before.tick;
        return ticks > 0 && ticks <= 3 ? (int) ticks : 0;
    }

    // At an integer tick use that exact volume. Between ticks the renderer
    // predicts the next one and resolves the pair at the display time.
    static long sampleTick(long tick, float fraction) {
        return fraction > 0 ? tick + 1 : tick;
    }

    float previousWeight(FieldFrame before, float fraction) {
        return fraction > 0 && fraction < 1 && elapsed(before) == 1 ? 1 - fraction : 0;
    }
}
