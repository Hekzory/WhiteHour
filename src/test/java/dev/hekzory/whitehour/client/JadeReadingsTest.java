package dev.hekzory.whitehour.client;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JadeReadingsTest {
    private static final BlockPos LAMP = new BlockPos(0, 70, 3);
    private static final BlockPos POST = new BlockPos(3, 70, 3);

    @AfterEach void clear() {
        JadeReadings.clear();
    }

    @Test void onlyTheLastDrawnBlockSuppressesManualReadings() {
        JadeReadings.beginFrame();
        assertFalse(JadeReadings.visible(LAMP));
        JadeReadings.drawn(LAMP, 80, 0, 240, 52);
        JadeReadings.beginFrame();
        assertTrue(JadeReadings.visible(LAMP));
        assertFalse(JadeReadings.visible(POST));
        JadeReadings.drawn(POST, 80, 0, 240, 52);
        JadeReadings.beginFrame();
        assertFalse(JadeReadings.visible(LAMP));
        assertTrue(JadeReadings.visible(POST));
        JadeReadings.beginFrame();
        assertFalse(JadeReadings.visible(POST));
    }

    @Test void unrelatedTooltipsOnlyMoveOverlappingCornersWhileVisible() {
        JadeReadings.drawn(null, 80, 0, 240, 52.25f);
        JadeReadings.beginFrame();
        assertFalse(JadeReadings.visible(LAMP));
        assertEquals(57, JadeReadings.avoid(8, 8, 130, 27, 240));
        assertEquals(8, JadeReadings.avoid(8, 8, 72, 27, 240));
        assertEquals(8, JadeReadings.avoid(240, 8, 72, 27, 240));
        assertEquals(53, JadeReadings.avoid(8, 53, 130, 27, 240));
        JadeReadings.beginFrame();
        assertEquals(8, JadeReadings.avoid(8, 8, 130, 27, 240));
    }

    @Test void largeTooltipsDoNotPushTheCornerIntoTheLowerHud() {
        JadeReadings.drawn(null, 0, 10, 160, 120);
        JadeReadings.beginFrame();
        assertEquals(8, JadeReadings.avoid(8, 8, 130, 42, 240));
        assertEquals(124, JadeReadings.avoid(8, 8, 130, 42, 300));
    }

    @Test void changingWorldsForgetsBothFrames() {
        JadeReadings.drawn(LAMP, 80, 0, 240, 52);
        JadeReadings.beginFrame();
        JadeReadings.drawn(POST, 80, 0, 240, 52);
        JadeReadings.clear();
        assertFalse(JadeReadings.visible(LAMP));
        assertEquals(8, JadeReadings.avoid(8, 8, 130, 27, 240));
        JadeReadings.beginFrame();
        assertFalse(JadeReadings.visible(POST));
        assertEquals(8, JadeReadings.avoid(8, 8, 130, 27, 240));
    }
}
