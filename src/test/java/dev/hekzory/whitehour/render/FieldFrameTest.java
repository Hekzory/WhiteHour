package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.MistPattern;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FieldFrameTest {
    private final byte[] heights = {1};
    private final byte[] currents = {2};

    private FieldFrame at(double x, double y, double z, long tick) {
        return FieldFrame.at(new Vec3(x, y, z), tick, MistPattern.NORMAL, 4, heights, currents);
    }

    @Test void bothLevelsRemainAlignedOnEitherSideOfTheOrigin() {
        for (int i = -124; i <= 124; i++) {
            double x = i * 0.125;
            var frame = at(x, x, -x, 0);
            assertEquals(0, frame.x() % 4);
            assertEquals(0, frame.z() % 4);
            assertEquals(0, frame.y() % 2);
            // The trilinear footprint at maximum blend distance still fits the near volume.
            assertTrue(Math.abs(x - frame.x()) + 17 <= 19.75);
            assertTrue(Math.abs(x + frame.z()) + 17 <= 19.75);
            assertTrue(Math.abs(x - frame.y()) + 6 <= 7.75);
        }
    }

    @Test void reuseRequiresTheSameTickWindAndTerrain() {
        var frame = at(0, 72, 0, 100);
        assertEquals(frame, at(-1.9, 72.99, 1.99, 100));
        assertNotEquals(frame, at(2, 72, 0, 100));
        assertNotEquals(frame, at(0, 72, 0, 101));
        assertNotEquals(frame, new FieldFrame(0, 72, 0, 100, MistPattern.NORMAL, 4, heights.clone(), currents));
        assertNotEquals(frame, new FieldFrame(0, 72, 0, 100, MistPattern.WINDY, 4, heights, currents));
        assertNotEquals(frame, new FieldFrame(0, 72, 0, 100, MistPattern.NORMAL, 5, heights, currents));
    }

    @Test void advectionOnlyAcceptsContinuousTimeAndNeighbouringGrids() {
        var old = at(0, 72, 0, 100);
        assertEquals(1, at(0, 72, 0, 101).elapsed(old));
        assertEquals(3, at(-4, 74, 4, 103).elapsed(old));
        assertEquals(0, old.elapsed(null));
        assertEquals(0, old.elapsed(old));
        assertEquals(0, at(0, 72, 0, 99).elapsed(old));
        assertEquals(0, at(0, 72, 0, 104).elapsed(old));
        assertEquals(0, at(8, 72, 0, 101).elapsed(old));
        assertEquals(0, at(0, 76, 0, 101).elapsed(old));
        assertEquals(0, at(0, 72, 12, 101).elapsed(old));
        assertEquals(0, new FieldFrame(0, 72, 0, 101, MistPattern.NORMAL, 4, heights.clone(), currents).elapsed(old));
        assertEquals(0, new FieldFrame(0, 72, 0, 101, MistPattern.NORMAL, 4, heights, currents.clone()).elapsed(old));
        assertEquals(0, new FieldFrame(0, 72, 0, 101, MistPattern.NORMAL, 5, heights, currents).elapsed(old));
        assertEquals(0, new FieldFrame(0, 72, 0, 101, MistPattern.DEEP, 4, heights, currents).elapsed(old));
    }

    @Test void interpolateBetweenAdjacentSamplesButNeverAcrossACut() {
        assertEquals(31, FieldFrame.sampleTick(31, 0));
        assertEquals(32, FieldFrame.sampleTick(31, 0.25f));
        assertEquals(32, FieldFrame.sampleTick(31, 1));
        var old = at(0, 72, 0, 31);
        var next = at(4, 72, 0, 32);
        assertEquals(0, next.previousWeight(old, 0));
        assertEquals(0.75f, next.previousWeight(old, 0.25f));
        assertEquals(0, next.previousWeight(old, 1));
        assertEquals(0, next.previousWeight(null, 0.25f));
        assertEquals(0, next.previousWeight(at(-4, 72, 0, 31), 0.25f));
        assertEquals(0, next.previousWeight(at(0, 72, 0, 30), 0.25f));
    }
}
