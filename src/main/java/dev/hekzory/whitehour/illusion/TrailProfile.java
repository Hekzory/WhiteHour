package dev.hekzory.whitehour.illusion;

import java.util.Arrays;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A short, preflighted route. Only the height varies along a straight horizontal walk. */
record TrailProfile(Vec3 middle, Vec3 travel, double[] edges, double[] heights) {
    @FunctionalInterface
    interface Ground {
        /** Return the nearest walkable height, or NaN for an unsafe sample. */
        double height(double x, double z, double previous);
    }

    static double top(VoxelShape shape, double x, double z) {
        // VoxelShape takes the two axes in cyclic order relative to Y.
        return shape.max(Direction.Axis.Y, z - Math.floor(z), x - Math.floor(x));
    }

    static TrailProfile trace(Vec3 middle, Vec3 travel, boolean flat, Ground ground) {
        double length = travel.length();
        if (length == 0) return new TrailProfile(middle, travel, new double[0], new double[0]);
        Vec3 start = middle.subtract(travel.scale(0.5));
        // Include every half-block crossing. A diagonal can clip a corner of a gap
        // or a stair tread for less than a quarter block between ordinary samples.
        int steps = 2 * (int) Math.ceil(2 * length);
        double[] edges = new double[steps + 3 + (int) Math.ceil(2 * (Math.abs(travel.x) + Math.abs(travel.z)))];
        for (int i = 0; i <= steps; i++) edges[i] = (double) i / steps;
        int n = crossings(edges, steps + 1, start.x, travel.x);
        n = crossings(edges, n, start.z, travel.z);
        Arrays.sort(edges, 0, n);
        int size = 1;
        for (int i = 1; i < n; i++) if (edges[i] - edges[size - 1] > 1e-9) edges[size++] = edges[i];
        double[] heights = new double[size - 1];
        // Grow from the visible midpoint in both directions. Each interval lies
        // within one stair quadrant and has one continuous level of support.
        int center = 0;
        while (edges[center] < 0.5 - 1e-9) center++;
        for (int direction : new int[]{-1, 1}) {
            double previous = middle.y;
            for (int i = direction < 0 ? center - 1 : center; i >= 0 && i < heights.length; i += direction) {
                double t = (edges[i] + edges[i + 1]) * 0.5;
                double y = ground.height(start.x + travel.x * t, start.z + travel.z * t, previous);
                if (!Double.isFinite(y) || Math.abs(y - previous) > (flat ? 0 : 1)) return null;
                heights[i] = previous = y;
            }
        }
        if (Math.abs(heights[center] - heights[center - 1]) > 1) return null;
        return new TrailProfile(middle, travel, edges, heights);
    }

    private static int crossings(double[] edges, int n, double start, double delta) {
        double end = start + delta;
        for (double v = Math.floor(Math.min(start, end) * 2) + 1; v < Math.max(start, end) * 2; v++) {
            edges[n++] = (v * 0.5 - start) / delta;
        }
        return n;
    }

    Vec3 at(double progress) {
        if (heights.length == 0) return middle;
        Vec3 point = middle.add(travel.scale(progress - 0.5));
        int left = 0;
        while (left + 1 < heights.length && edges[left + 1] <= progress) left++;
        int right = left + 1;
        double y = heights[left], top = y;
        // Expand outwards from the current tread. Each height is lifted only
        // once, even if both sides of a narrow dip are within one stride.
        double reach = 0.42 / travel.length();
        while (true) {
            double behind = left == 0 ? 1 : (progress - edges[left]) / Math.min(reach, 1 - edges[left]);
            double ahead = right == heights.length ? 1 : (edges[right] - progress) / Math.min(reach, edges[right]);
            double t = 1 - Math.min(behind, ahead);
            if (t <= 0) break;
            double height = behind < ahead ? heights[--left] : heights[right++];
            if (height <= top) continue;
            y += (height - top) * t * t * (3 - 2 * t);
            top = height;
        }
        return new Vec3(point.x, y, point.z);
    }
}
