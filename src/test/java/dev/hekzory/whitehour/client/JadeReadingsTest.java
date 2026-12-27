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
        assertEquals(57, JadeReadings.place(null, 320, 240, 130, 27, false).y());
        assertEquals(8, JadeReadings.place(null, 320, 240, 72, 27, false).y());
        assertEquals(8, JadeReadings.place(new ReadingLayout(240, 8, 250, 49), 320, 240, 72, 27, false).y());
        assertEquals(53, JadeReadings.place(new ReadingLayout(8, 53, 50, 90), 320, 240, 130, 27, false).y());
        JadeReadings.beginFrame();
        assertEquals(8, JadeReadings.place(null, 320, 240, 130, 27, false).y());
    }

    @Test void largeTooltipsDoNotPushTheCornerIntoTheLowerHud() {
        JadeReadings.drawn(null, 0, 10, 160, 120);
        JadeReadings.beginFrame();
        assertEquals(new ReadingLayout(182, 8, -1, -1), JadeReadings.place(null, 320, 240, 130, 42, false));
        assertEquals(124, JadeReadings.place(null, 320, 300, 130, 42, false).y());
    }

    @Test void coveredHandAndTargetLoseTheirPinsOnlyWhenTheyNeedToMove() {
        for (boolean right : new boolean[]{false, true}) {
            var hand = ReadingLayout.hand(480, 270, 142, 27, right);
            JadeReadings.drawn(null, hand.x(), hand.y(), hand.x() + 142, hand.y() + 27);
            JadeReadings.beginFrame();
            var moved = JadeReadings.place(hand, 480, 270, 142, 27, false);
            assertEquals(-1, moved.pinX());
            assertTrue(moved.y() + 27 <= hand.y());
            JadeReadings.beginFrame();
            assertEquals(hand, JadeReadings.place(hand, 480, 270, 142, 27, false));
        }
        var target = ReadingLayout.target(480, 270, 120, 27, 240, 135, 24);
        JadeReadings.drawn(null, 260, 110, 480, 170);
        JadeReadings.beginFrame();
        assertEquals(ReadingLayout.corner(270, 27, true), JadeReadings.place(target, 480, 270, 120, 27, true));
    }

    @Test void ifNeitherCornerFitsPreferTheSmallerOverlap() {
        JadeReadings.drawn(null, 0, 0, 220, 200);
        JadeReadings.beginFrame();
        assertEquals(new ReadingLayout(182, 8, -1, -1), JadeReadings.place(null, 320, 240, 130, 42, false));
    }

    @Test void useTheLastAvailableRowIfThereIsNoRoomForPadding() {
        for (int bottom : new int[]{120, 125}) {
            JadeReadings.drawn(null, 0, 0, 320, bottom);
            JadeReadings.beginFrame();
            assertEquals(new ReadingLayout(8, 120, -1, -1), JadeReadings.place(null, 320, 240, 130, 42, false));
        }
    }

    @Test void changingWorldsForgetsBothFrames() {
        JadeReadings.drawn(LAMP, 80, 0, 240, 52);
        JadeReadings.beginFrame();
        JadeReadings.drawn(POST, 80, 0, 240, 52);
        JadeReadings.clear();
        assertFalse(JadeReadings.visible(LAMP));
        assertEquals(8, JadeReadings.place(null, 320, 240, 130, 27, false).y());
        JadeReadings.beginFrame();
        assertFalse(JadeReadings.visible(POST));
        assertEquals(8, JadeReadings.place(null, 320, 240, 130, 27, false).y());
    }
}
