package dev.hekzory.whitehour.world;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BellPatternTest {
    @Test
    void eachListenerGetsOnlyTheNearestAudibleBell() {
        var west = new BlockPos(-5, 64, 0);
        var east = new BlockPos(5, 64, 0);
        var bells = List.of(east, west);
        var middle = new Vec3(0.5, 64.5, 0.5);
        assertEquals(west, BellPattern.nearest(bells, middle.add(-4, 0, 0)));
        assertEquals(east, BellPattern.nearest(bells, middle.add(4, 0, 0)));
        assertEquals(west, BellPattern.nearest(bells, middle));
        assertEquals(west, BellPattern.nearest(bells.reversed(), middle));
        assertEquals(east, BellPattern.nearest(List.of(east), middle));
        assertNull(BellPattern.nearest(List.of(), middle));
        assertNull(BellPattern.nearest(bells, Vec3.atCenterOf(east).add(0, 32, 0)));
        assertEquals(east, BellPattern.nearest(bells, Vec3.atCenterOf(east).add(0, 31.99, 0)));
    }

    @Test
    void threeWarningStrokesButOnlyOneAllClear() {
        BellPattern chimes = new BellPattern();
        assertEquals(BellPattern.Strike.WARNING, chimes.start(true, 56));
        for (long tick = 56; tick < 200; tick++) {
            assertEquals(tick == 92 || tick == 128, chimes.repeat(tick, true));
            assertFalse(chimes.repeat(tick, true)); // Empty server. The clock stands still.
        }
        assertEquals(BellPattern.Strike.ALL_CLEAR, chimes.start(false, 212));
        assertFalse(chimes.repeat(300, true));
    }

    @Test
    void abortedOrShortWarningsLeaveNoQueuedStrokes() {
        BellPattern chimes = new BellPattern();
        chimes.start(true, 0);
        assertFalse(chimes.repeat(36, false));
        assertFalse(chimes.repeat(72, true));
        chimes.start(true, 80);
        chimes.start(false, 90);
        assertFalse(chimes.repeat(126, true));
        chimes.start(true, 130);
        chimes.reset();
        assertFalse(chimes.repeat(180, true));
    }
}
