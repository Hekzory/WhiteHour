package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.Phase;
import net.minecraft.util.Mth;

/** Two adjacent visual ticks. Protection and exposure always use the live snapshot. */
public record WaveMotion(Phase phase, float fromStrength, float strength, float fromProgress, float progress) {
    public static final WaveMotion CLEAR = start(Phase.CLEAR, 0, 0);

    public static WaveMotion start(Phase phase, float strength, float progress) {
        return new WaveMotion(phase, strength, strength, progress, progress);
    }

    public WaveMotion tick(Phase next, float target, float position) {
        if (phase == next && fromStrength == target && strength == target
                && fromProgress == position && progress == position) return this;
        // Server samples normally arrive five ticks apart. Keep the existing
        // strength response and move the front and residual dew at the same rate.
        // Progress changes meaning at phase boundaries, even reversing in CLEAR.
        float previous = phase == next ? progress : position;
        if (next == Phase.CLEAR && position == 0) previous = 0;
        float start = target == 0 ? 0 : strength;
        return new WaveMotion(next, start, Mth.lerp(0.3f, start, target),
                previous, Mth.lerp(0.3f, previous, position));
    }

    public float strength(float partialTick) {
        return Mth.lerp(partialTick, fromStrength, strength);
    }

    public float progress(float partialTick) {
        return Mth.lerp(partialTick, fromProgress, progress);
    }
}
