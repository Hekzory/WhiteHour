package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.MistPattern;
import net.minecraft.world.phys.Vec3;

/** Both cascades share an origin. Moving it shifts each by an integer number of cells. */
record FieldFrame(int x, int y, int z, long tick, MistPattern pattern, int seed, Continuity continuity) {
    /** Roof snapshots share this identity while their overlapping terrain and airflow agree. */
    static final class Continuity {}

    static FieldFrame at(Vec3 eye, long tick, MistPattern pattern, int seed, Continuity continuity) {
        return new FieldFrame(snap(eye.x, 4), snap(eye.y, 2), snap(eye.z, 4), tick, pattern, seed, continuity);
    }

    private static int snap(double value, int stride) {
        return (int) Math.floor(value / stride + 0.5) * stride;
    }

    private boolean adjacent(FieldFrame other) {
        return Math.abs(x - other.x) <= 4 && Math.abs(z - other.z) <= 4 && Math.abs(y - other.y) <= 2;
    }

    // A changed roof, world or wind invalidates the transport, as do clock jumps and camera cuts.
    int elapsed(FieldFrame before) {
        if (before == null || pattern != before.pattern || seed != before.seed
                || continuity != before.continuity || !adjacent(before)) return 0;
        long ticks = tick - before.tick;
        return ticks > 0 && ticks <= 3 ? (int) ticks : 0;
    }

    // A grid shift between two frames of the same tick replaces that tick's
    // prediction. Replay the original step only when both predictions have
    // the same valid predecessor. A cut cannot resurrect older history.
    FieldFrame history(FieldFrame frame, FieldFrame prior) {
        if (equals(frame)) return prior;
        if (frame != null && tick == frame.tick && adjacent(frame)
                && frame.elapsed(prior) > 0 && elapsed(prior) > 0) return prior;
        return frame;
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
