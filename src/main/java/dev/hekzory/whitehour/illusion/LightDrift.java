package dev.hekzory.whitehour.illusion;

import net.minecraft.world.phys.Vec3;

/** One continuous arc with a soft entrance and exit. Never loops or pulses like a real signal. */
public record LightDrift(Vec3 origin, Vec3 drift) {
    public static final int TICKS = 74;

    private static double ease(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static float glow(int age) {
        return (float) (ease(age / 17.0) * ease((TICKS - age) / 28.0));
    }

    Vec3 at(int age) {
        double t = ease((double) age / TICKS);
        return origin.add(drift.scale(t)).add(0, 0.16 * Math.sin(t * Math.PI), 0);
    }
}
