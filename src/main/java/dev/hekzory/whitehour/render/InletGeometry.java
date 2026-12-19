package dev.hekzory.whitehour.render;

import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.VoxelShape;

/** World-space geometry of the air entering through a wall. */
final class InletGeometry {
    enum Cell { OUTDOORS, COVERED, WALL, UNKNOWN }

    private InletGeometry() {}

    static Direction inward(BlockPos at, boolean door, Direction facing, Function<BlockPos, Cell> sample) {
        if (door) {
            // The door can be placed from either side. Trace both wall normals
            // past a covered porch. In a tie use the block's placement direction.
            int forward = outsideDistance(at, facing, sample);
            int backward = outsideDistance(at, facing.getOpposite(), sample);
            return forward < backward ? facing.getOpposite() : facing;
        }
        // A window needs a jamb. The edge of a bridge is not a window.
        for (var dir : Direction.Plane.HORIZONTAL) {
            if (sample.apply(at.relative(dir)) == Cell.OUTDOORS
                    && (sample.apply(at.relative(dir.getClockWise())) == Cell.WALL
                    || sample.apply(at.relative(dir.getCounterClockWise())) == Cell.WALL)) return dir.getOpposite();
        }
        return null;
    }

    private static int outsideDistance(BlockPos at, Direction side, Function<BlockPos, Cell> sample) {
        for (int i = 1; i <= 6; i++) {
            Cell cell = sample.apply(at.relative(side, i));
            if (cell == Cell.OUTDOORS) return i;
            if (cell != Cell.COVERED) break;
        }
        return Integer.MAX_VALUE;
    }

    static float floorDrop(BlockPos at, Direction inward, Function<BlockPos, VoxelShape> collision) {
        // Sample inside the room so a window sill doesn't become the floor.
        BlockPos column = at.relative(inward);
        for (int down = 0; down <= 3; down++) {
            VoxelShape shape = collision.apply(column.below(down));
            if (shape == null) return 0;
            double top = shape.max(Direction.Axis.Y, 0.5, 0.5);
            // The centre of the sheet starts 0.18 below the opening's centre.
            // Settle 0.22 above the actual surface, including stairs and slabs.
            if (Double.isFinite(top)) return (float) Math.max(0, down + 0.1 - top);
        }
        return 3; // Beyond the maximum fall along a 4.6-block plume.
    }
}
