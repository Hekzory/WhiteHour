package dev.hekzory.whitehour.illusion;

import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FootstepEchoTest {
    private static final SoundEvent WOOD = SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace("block.wood.step"));
    private static final SoundEvent GRAVEL = SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace("block.gravel.step"));
    private final FootstepEcho echo = new FootstepEcho();

    @Test void onlyCountCrossingsOfTheVanillaStepThreshold() {
        assertFalse(echo.advance(0, 0));
        assertFalse(echo.advance(1, 0.1f));
        assertFalse(echo.advance(8, 1));
        assertTrue(echo.advance(9, 1.15f));
        assertFalse(echo.advance(10, 1.15f));
        assertFalse(echo.advance(14, 1.95f));
        assertTrue(echo.advance(15, 2.1f));
    }

    @Test void replayTheLastFourStepsInMaterialAndRhythmOrderOnlyOnce() {
        assertFalse(echo.advance(0, 4.7f));
        int count = 0;
        for (int tick : new int[]{3, 10, 18, 24, 29}) {
            assertTrue(echo.advance(tick, 5.1f + count++));
            echo.remember(tick, tick < 24 ? WOOD : GRAVEL);
        }
        assertEquals(List.of(new FootstepEcho.Step(10, WOOD), new FootstepEcho.Step(18, WOOD),
                new FootstepEcho.Step(24, GRAVEL), new FootstepEcho.Step(29, GRAVEL)), echo.take());
        assertTrue(echo.take().isEmpty());
    }

    @Test void aPauseOrResetCannotJoinTwoWalks() {
        echo.advance(1, 1.1f);
        echo.remember(1, GRAVEL);
        echo.remember(8, WOOD);
        echo.remember(14, WOOD);
        echo.advance(40, 1.1f);
        assertTrue(echo.idle(40));
        assertTrue(echo.take().isEmpty());
        echo.remember(41, GRAVEL);
        echo.remember(48, WOOD);
        echo.clear();
        assertFalse(echo.idle(100));
        assertFalse(echo.advance(100, 22.8f));
        echo.remember(102, WOOD);
        assertTrue(echo.take().isEmpty());
    }
}
