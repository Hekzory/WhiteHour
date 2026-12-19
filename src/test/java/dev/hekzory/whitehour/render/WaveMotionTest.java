package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.Phase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WaveMotionTest {
    @Test void newPacketsDoNotMoveTheStartOfAFrame() {
        var a = WaveMotion.start(Phase.WARNING, 0.26f, 0.4f);
        var b = a.tick(Phase.WARNING, 0.39f, 0.6f);
        assertEquals(a.strength(), b.strength(0));
        assertEquals(a.progress(), b.progress(0));
        assertEquals(0.2795f, b.strength(0.5f), 1e-6f);
        assertEquals(0.43f, b.progress(0.5f), 1e-6f);
        var c = b.tick(Phase.WARNING, 0.39f, 0.6f);
        assertEquals(b.strength(1), c.strength(0));
        assertEquals(b.progress(1), c.progress(0));
    }

    @Test void retreatBecomesDewAndStopClearsItImmediately() {
        var retreat = WaveMotion.start(Phase.RETREAT, 0.01f, 0.99f);
        var dew = retreat.tick(Phase.CLEAR, 0, 1);
        assertEquals(0, dew.strength(0));
        assertEquals(1, dew.progress(0));
        var evaporating = dew.tick(Phase.CLEAR, 0, 0.9f);
        assertEquals(0.985f, evaporating.progress(0.5f), 1e-6f);
        assertEquals(WaveMotion.CLEAR, evaporating.tick(Phase.CLEAR, 0, 0));
    }

    @Test void joiningMidWaveAndStartingANewPhaseDoNotReplayEarlierProgress() {
        var peak = WaveMotion.start(Phase.WHITEOUT, 1, 0);
        assertEquals(1, peak.strength(0));
        var retreat = peak.tick(Phase.RETREAT, 0.75f, 0.25f);
        assertEquals(0.25f, retreat.progress(0));
        assertEquals(1, retreat.strength(0));
        assertEquals(0.925f, retreat.strength(1), 1e-6f);
        assertEquals(WaveMotion.CLEAR, retreat.tick(Phase.CLEAR, 0, 0));
    }
}
