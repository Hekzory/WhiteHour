package dev.hekzory.whitehour.render;

import net.minecraft.world.phys.Vec3;

/** One optical limit for the full-resolution composite and terrain submission. */
public record MistHorizon(float end, float amount, float top, float shoulder) {
    public static final MistHorizon CLEAR = new MistHorizon(1, 0, 0, 1);

    static MistHorizon at(int visibility, int ceiling, int denseBelow, float strength, double eyeY) {
        float span = ceiling - denseBelow;
        float top = ceiling - span / 3;
        float shoulder = span / 4;
        if (strength <= 0.65f || eyeY >= top) return CLEAR;
        // Don't close the background during the warning. Lengthen the path
        // before opening it again on retreat. No dependence on graphics settings.
        float t = Math.min(1, (strength - 0.65f) / 0.25f);
        float end = Math.max(24, visibility * 1.2f) / strength;
        float altitude = Math.min(1, (float) ((top - eyeY) * 3 / span));
        return new MistHorizon(end, smooth(t) * smooth(altitude), top, shoulder);
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    /** Test the closest face and the highest possible ray, never the centre.
     * Allow a block of model overhang and a block of camera translation.
     * Keep a further four blocks between the opaque horizon and a skipped face. */
    public record View(double x, double y, double z, double rangeSquared, double slopeSquared) {
        public boolean hides(int originX, int originY, int originZ) {
            double dx = Math.max(0, Math.abs(originX + 8.0 - x) - 10);
            double dz = Math.max(0, Math.abs(originZ + 8.0 - z) - 10);
            double horizontal = dx * dx + dz * dz;
            if (horizontal < rangeSquared) return false;
            double rise = originY + 17.0 - y;
            return rise <= 0 || rise * rise <= horizontal * slopeSquared;
        }
    }

    View view(Vec3 eye, double wardReach) {
        if (amount < 1 || eye.y + 2 >= top) return null;
        // A ray may meet a ward on the way. Even in that case it has
        // completely closed eight blocks beyond the last possible rim.
        double far = Math.max(end, wardReach + 8);
        double slope = (top - eye.y - 2) / far;
        return new View(eye.x, eye.y, eye.z, (far + 4) * (far + 4), slope * slope);
    }
}
