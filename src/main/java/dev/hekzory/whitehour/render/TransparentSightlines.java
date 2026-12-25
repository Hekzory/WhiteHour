package dev.hekzory.whitehour.render;

/**
 * Classic transparency can write near water or glass depth while retaining
 * colour from much farther away. Keep the backdrop in those directions.
 * A bit covers a whole horizontal wedge, at every elevation.
 */
public final class TransparentSightlines {
    private long occupied;

    public void clear() { occupied = 0; }

    public boolean full() { return occupied == -1L; }

    public void include(MistHorizon.View view, int x, int y, int z) {
        if (full()) return;
        double dx = x + 8.0 - view.x(), dy = y + 8.0 - view.y(), dz = z + 8.0 - view.z();
        double nearX = Math.max(0, Math.abs(dx) - 10);
        double nearY = Math.max(0, Math.abs(dy) - 10);
        double nearZ = Math.max(0, Math.abs(dz) - 10);
        if (nearX * nearX + nearY * nearY + nearZ * nearZ <= view.rangeSquared()) {
            occupied |= wedges(dx, dz);
        }
    }

    public boolean hides(MistHorizon.View view, int x, int y, int z) {
        return !full() && view.hides(x, y, z)
                && (occupied == 0 || (occupied & wedges(x + 8.0 - view.x(), z + 8.0 - view.z())) == 0);
    }

    // The projected box spans a single interval shorter than half a turn
    // unless the camera is inside it. Include both endpoint bins and wrap.
    private static long wedges(double x, double z) {
        double left = x - 9, right = x + 9, near = z - 9, far = z + 9;
        if (left <= 0 && right >= 0 && near <= 0 && far >= 0) return -1L;
        int center = sector(x, z);
        int a = relative(center, left, near), b = relative(center, right, near);
        int c = relative(center, left, far), d = relative(center, right, far);
        int first = Math.min(Math.min(a, b), Math.min(c, d));
        int last = Math.max(Math.max(a, b), Math.max(c, d));
        return Long.rotateLeft(-1L >>> (63 - (last - first)), center + first);
    }

    private static int relative(int center, double x, double z) {
        return ((sector(x, z) - center + 32) & 63) - 32;
    }

    // Monotone around the four sides of a diamond, without atan2.
    private static int sector(double x, double z) {
        double u = x / (Math.abs(x) + Math.abs(z));
        return (int) Math.floor(z >= 0 ? 16 - 16 * u : 48 + 16 * u);
    }
}
