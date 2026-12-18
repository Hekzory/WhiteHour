package dev.hekzory.whitehour.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BellPatternTest {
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
