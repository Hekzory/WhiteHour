package dev.hekzory.whitehour.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Uses the world's active clock so an empty server does not advance the chimes. */
final class BellPattern {
    enum Strike { WARNING, ALL_CLEAR }
    static final int RANGE = 32;

    private long next;
    private int repeats;

    static BlockPos nearest(Iterable<BlockPos> bells, Vec3 listener) {
        BlockPos nearest = null;
        double best = RANGE * RANGE;
        for (var pos : bells) {
            double distance = pos.distToCenterSqr(listener);
            if (distance < best || (distance == best && nearest != null && pos.compareTo(nearest) < 0)) {
                nearest = pos;
                best = distance;
            }
        }
        return nearest;
    }

    Strike start(boolean warning, long now) {
        repeats = warning ? 2 : 0;
        next = now + 36;
        return warning ? Strike.WARNING : Strike.ALL_CLEAR;
    }

    boolean repeat(long now, boolean warning) {
        if (!warning) reset();
        if (repeats == 0 || now < next) return false;
        repeats--;
        next = now + 36;
        return true;
    }

    void reset() {
        repeats = 0;
    }
}
