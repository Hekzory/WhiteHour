package dev.hekzory.whitehour.world;

import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LanternSignalTest {
    @Test
    void theSignalIsHandSpecificAndLastsThreeSeconds() {
        var main = new WardLanternItem.Signal(42, false);
        var off = new WardLanternItem.Signal(42, true);
        assertEquals(InteractionHand.MAIN_HAND, main.hand());
        assertEquals(InteractionHand.OFF_HAND, off.hand());
        assertEquals(0, main.lift(41, 0.9f));
        assertEquals(0, main.lift(42, 0));
        assertEquals(1, main.lift(49, 0));
        assertEquals(1, main.lift(95, 0));
        assertEquals(0, main.lift(102, 0));
        assertEquals(0, main.lift(120, 0));
    }

    @Test
    void bothEdgesInterpolateEvenAfterLongWorldUptime() {
        long start = 1L << 30;
        var signal = new WardLanternItem.Signal(start, false);
        assertEquals(0.5f, signal.lift(start + 3, 0.5f));
        assertEquals(0.5f, signal.lift(start + 56, 0.5f));
        for (int tick = 0; tick < 7; tick++) {
            assertTrue(signal.lift(start + tick, 0) < signal.lift(start + tick, 0.5f));
            assertTrue(signal.lift(start + 53 + tick, 0) > signal.lift(start + 53 + tick, 0.5f));
        }
    }

    @Test
    void twoSmoothPulsesShareTheGesturesClockWithoutLooping() {
        long start = 1L << 30;
        var signal = new WardLanternItem.Signal(start, true);
        for (int peak : new int[]{16, 39}) {
            assertEquals(1, signal.pulse(start + peak, 0));
            assertEquals(0.5f, signal.pulse(start + peak - 5, 0));
            for (int offset = 0; offset < 10; offset++) {
                float current = signal.pulse(start + peak + offset, 0);
                float later = signal.pulse(start + peak + offset, 0.5f);
                assertTrue(current > later && later > signal.pulse(start + peak + offset + 1, 0));
                assertEquals(later, signal.pulse(start + peak - offset - 1, 0.5f));
            }
        }
        for (int tick = -60; tick <= 120; tick++) {
            if (tick <= 6 || (tick >= 26 && tick <= 29) || tick >= 49) {
                assertEquals(0, signal.pulse(start + tick, 0));
            }
        }
    }
}
