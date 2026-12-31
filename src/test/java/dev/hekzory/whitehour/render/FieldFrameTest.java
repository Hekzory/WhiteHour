package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.MistPattern;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FieldFrameTest {
    private final FieldFrame.Continuity terrain = new FieldFrame.Continuity();

    private FieldFrame at(double x, double y, double z, long tick) {
        return FieldFrame.at(new Vec3(x, y, z), tick, MistPattern.NORMAL, 4, terrain);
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
        assertNotEquals(frame, new FieldFrame(0, 72, 0, 100, MistPattern.NORMAL, 4, new FieldFrame.Continuity()));
        assertNotEquals(frame, new FieldFrame(0, 72, 0, 100, MistPattern.WINDY, 4, terrain));
        assertNotEquals(frame, new FieldFrame(0, 72, 0, 100, MistPattern.NORMAL, 5, terrain));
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
        assertEquals(0, new FieldFrame(0, 72, 0, 101, MistPattern.NORMAL, 4, new FieldFrame.Continuity()).elapsed(old));
        assertEquals(0, new FieldFrame(0, 72, 0, 101, MistPattern.NORMAL, 5, terrain).elapsed(old));
        assertEquals(0, new FieldFrame(0, 72, 0, 101, MistPattern.DEEP, 4, terrain).elapsed(old));
    }

    @Test void snappingDuringAPredictionReusesThePreviousTickWithoutAdvancingTwice() {
        var old = at(0, 72, 0, 30);
        var predicted = at(1.99, 72.99, -1.99, 31);
        var shifted = at(2.01, 73.01, -2.01, 31);
        assertSame(old, predicted.history(predicted, old));
        assertSame(old, shifted.history(predicted, old));
        assertEquals(0.75f, shifted.previousWeight(shifted.history(predicted, old), 0.25f));
        assertSame(old, predicted.history(shifted, old));
        assertSame(shifted, at(4, 74, -4, 32).history(shifted, old));
    }

    @Test void sameTickShiftCannotResurrectACutOrFollowATeleport() {
        var old = at(0, 72, 0, 30);
        var predicted = at(4, 72, 0, 31);
        var cut = at(8, 72, 0, 31);
        var changed = new FieldFrame(4, 72, 0, 31, MistPattern.NORMAL, 4, new FieldFrame.Continuity());
        assertSame(predicted, changed.history(predicted, old));
        assertSame(changed, predicted.history(changed, old));
        assertSame(predicted, cut.history(predicted, old));
        assertSame(cut, predicted.history(cut, old));
        assertSame(predicted, at(-4, 72, 0, 31).history(predicted, old));
        assertSame(predicted, at(0, 72, 0, 31).history(predicted, null));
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
