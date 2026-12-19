package dev.hekzory.whitehour.render;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.render.InletGeometry.Cell.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class InletGeometryTest {
    private static final BlockPos AT = new BlockPos(-16, 70, 5);

    @Test void eitherDoorPlacementFacesIntoTheRoomEvenUnderAPorch() {
        for (var side : Direction.Plane.HORIZONTAL) {
            for (int depth : new int[]{1, 4}) {
                BlockPos outside = AT.relative(side, depth);
                for (var facing : new Direction[]{side, side.getOpposite()}) {
                    assertEquals(side.getOpposite(), InletGeometry.inward(AT, true, facing,
                            pos -> pos.equals(outside) ? OUTDOORS : COVERED));
                }
            }
        }
    }

    @Test void wallsAndMissingChunksStopTheSearchAndTiesUseTheDoorNormal() {
        for (var obstacle : new InletGeometry.Cell[]{WALL, UNKNOWN}) {
            assertEquals(Direction.EAST, InletGeometry.inward(AT, true, Direction.EAST,
                    pos -> pos.equals(AT.east()) ? obstacle : pos.equals(AT.east(2)) ? OUTDOORS : COVERED));
        }
        assertEquals(Direction.SOUTH, InletGeometry.inward(AT, true, Direction.SOUTH, pos -> COVERED));
    }

    @Test void aWindowNeedsAJambAndAnUncoveredSide() {
        assertEquals(Direction.NORTH, InletGeometry.inward(AT, false, Direction.WEST,
                pos -> pos.equals(AT.east()) ? WALL : pos.equals(AT.south()) ? OUTDOORS : COVERED));
        assertNull(InletGeometry.inward(AT, false, Direction.NORTH,
                pos -> pos.equals(AT.south()) ? OUTDOORS : COVERED));
        assertNull(InletGeometry.inward(AT, false, Direction.NORTH, pos -> WALL));
    }

    @Test void floorDropFollowsTheInteriorCollisionSurfaceRatherThanTheSill() {
        var floor = AT.north().below();
        assertEquals(0.1f, InletGeometry.floorDrop(AT, Direction.NORTH,
                pos -> pos.equals(floor) ? Shapes.block() : Shapes.empty()));
        assertEquals(1.1f, InletGeometry.floorDrop(AT.above(), Direction.NORTH,
                pos -> pos.equals(floor) || pos.equals(AT) ? Shapes.block() : Shapes.empty()));
        var slab = Shapes.box(0, 0, 0, 1, 0.5, 1);
        assertEquals(0.6f, InletGeometry.floorDrop(AT, Direction.NORTH,
                pos -> pos.equals(floor) ? slab : Shapes.empty()));
        assertEquals(0, InletGeometry.floorDrop(AT, Direction.NORTH, pos -> null));
        assertEquals(3, InletGeometry.floorDrop(AT, Direction.NORTH, pos -> Shapes.empty()));
    }
}
