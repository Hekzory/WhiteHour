package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.Phase;
import dev.hekzory.whitehour.render.LocalLights.Sources;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalLightsTest {
    @Test void onlyACompletelyClearFrameCanSkipOtherEmitters() {
        var retreat = WaveMotion.start(Phase.RETREAT, 0.05f, 0.95f);
        assertEquals(Sources.MIST, Sources.forWave(retreat));
        assertEquals(Sources.MIST, Sources.forWave(new WaveMotion(Phase.CLEAR, 0.05f, 0, 1, 1)));
        var dew = retreat.tick(Phase.CLEAR, 0, 1);
        assertEquals(Sources.DEW, Sources.forWave(dew));
        assertEquals(Sources.MIST, Sources.forWave(dew.tick(Phase.WARNING, 0, 0)));
        assertEquals(Sources.MIST, Sources.forWave(dew.tick(Phase.WHITEOUT, 1, 0)));
    }
}
