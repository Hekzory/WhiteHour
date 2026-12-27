package dev.hekzory.whitehour.illusion;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TrailProfileTest {
    @Test void collisionHeightUsesTheActualTreadEvenInNegativeCoordinates() {
        var slab = Shapes.box(0, 0, 0, 1, 0.5, 1);
        var east = Shapes.or(slab, Shapes.box(0.5, 0.5, 0, 1, 1, 1));
        var north = Shapes.or(slab, Shapes.box(0, 0.5, 0, 1, 1, 0.5));
        assertEquals(0.5, TrailProfile.top(slab, 2.7, 45.7));
        assertEquals(0.5, TrailProfile.top(east, -1.75, -0.75));
        assertEquals(1, TrailProfile.top(east, -1.25, -0.75));
        assertEquals(1, TrailProfile.top(north, 32.2, 0.25));
        assertEquals(0.5, TrailProfile.top(north, 32.2, 0.75));
        assertFalse(Double.isFinite(TrailProfile.top(Shapes.empty(), 0, 0)));
    }

    @Test void ascentAndDescentAreSmoothAndNeverSinkThroughSteps() {
        Vec3 middle = new Vec3(0, 70, 0.25);
        Vec3 travel = new Vec3(5, 0, 0);
        TrailProfile.Ground stairs = (x, z, y) -> 70 + Math.floor(x * 2) / 2;
        var up = TrailProfile.trace(middle, travel, false, stairs);
        var down = TrailProfile.trace(middle, travel.reverse(), false, stairs);
        assertNotNull(up);
        assertNotNull(down);
        double previous = up.at(0).y;
        for (int i = 1; i < 500; i++) {
            double t = i / 500.0;
            Vec3 feet = up.at(t);
            assertEquals(feet.y, down.at(1 - t).y, 1e-10);
            assertTrue(feet.y >= stairs.height(feet.x, feet.z, previous) - 1e-10);
            assertTrue(feet.y >= previous && feet.y - previous < 0.025);
            previous = feet.y;
        }
    }

    @Test void aSingleBlockRiseIsAllowedButWallsAndDropsAreNot() {
        var middle = new Vec3(0.1, 72, -4.5);
        var travel = new Vec3(4, 0, 0);
        var path = TrailProfile.trace(middle, travel, false, (x, z, prev) -> x < 1 ? 72 : 73);
        assertNotNull(path);
        assertEquals(72, path.at(0).y);
        assertEquals(73, path.at(1).y);
        assertNull(TrailProfile.trace(middle, travel, false, (x, z, prev) -> x < 1 ? 72 : 74));
        assertNull(TrailProfile.trace(middle, travel, false, (x, z, prev) -> x < 1 ? 72 : 70));
        assertNull(TrailProfile.trace(middle, travel, true, (x, z, prev) -> x < 1 ? 72 : 72.5));
    }

    @Test void aDiagonalMayNotCutAcrossTheCornerOfAnUnsafeCell() {
        var middle = new Vec3(0.05, 70, 0.06);
        var travel = new Vec3(4, 0, 4);
        var trail = TrailProfile.trace(middle, travel, false,
                (x, z, prev) -> x < 1 && z >= 1 ? Double.NaN : 70);
        assertNull(trail);
    }

    @Test void overlappingStepsAcrossANarrowDipCannotLaunchTheFigure() {
        var middle = new Vec3(0.05, 70, 0.06);
        var travel = new Vec3(Math.sqrt(8), 0, Math.sqrt(8));
        TrailProfile.Ground corner = (x, z, prev) -> x < 1 && z >= 1 ? 69 : 70;
        var forward = TrailProfile.trace(middle, travel, false, corner);
        var reverse = TrailProfile.trace(middle, travel.reverse(), false, corner);
        assertNotNull(forward);
        assertNotNull(reverse);
        for (int i = 0; i <= 1000; i++) {
            double t = i / 1000.0;
            Vec3 feet = forward.at(t);
            assertEquals(feet.y, reverse.at(1 - t).y, 1e-10);
            assertTrue(feet.y <= 70 && feet.y > 69.99);
            assertTrue(feet.y >= corner.height(feet.x, feet.z, 70));
        }
    }

    @Test void flatTrailsAndStationaryFiguresRetainTheirPositions() {
        var middle = new Vec3(-0.15, 70.5, 4.5);
        var travel = new Vec3(0, 0, 2.58);
        var trail = TrailProfile.trace(middle, travel, true, (x, z, prev) -> 70.5);
        assertNotNull(trail);
        assertEquals(middle.subtract(travel.scale(0.5)), trail.at(0));
        assertEquals(middle, trail.at(0.5));
        assertEquals(middle.add(travel.scale(0.5)), trail.at(1));
        assertEquals(middle, TrailProfile.trace(middle, Vec3.ZERO, false, (x, z, prev) -> 70.5).at(0.7));
    }
}
