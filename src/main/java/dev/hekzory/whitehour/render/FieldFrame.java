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
}
