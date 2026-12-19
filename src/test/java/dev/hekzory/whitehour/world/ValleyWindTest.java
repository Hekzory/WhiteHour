package dev.hekzory.whitehour.world;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ValleyWindTest {
    private static final int SIDE = 15;
    private static final int EAST = 60700;
    private final byte[] height = new byte[4 * SIDE * SIDE];
    private final int center = (SIDE * 7 + 7) * 4;

    private void cell(int x, int z, int y, int depth) {
        int i = (z * SIDE + x) * 4;
        height[i] = height[i + 1] = (byte) y;
        height[i + 2] = (byte) depth;
        height[i + 3] = 127;
    }

    @Test void cliffCastsAWakeOnlyDownwind() {
        cell(7, 7, 70, 0);
        for (int x = 8; x < SIDE; x++) cell(x, 7, 84, 0);
        byte[] east = ValleyWind.currents(height, SIDE, EAST);
        assertEquals(252, east[center] & 255);
        assertEquals(0, east[center + 1]);
        byte[] west = ValleyWind.currents(height, SIDE, EAST - 32768);
        assertEquals(252, west[center + 1] & 255);
        assertEquals(0, west[center]);
    }

    @Test void aChannelBetweenTallBanksRemainsOpenUnderTheDeck() {
        cell(7, 7, 70, 255);
        for (int d = 1; d <= 5; d++) {
            cell(7 + d, 7, 75, 5);
            cell(7, 7 + d, 77, 0);
            cell(7, 7 - d, 77, 0);
        }
        byte[] flow = ValleyWind.currents(height, SIDE, EAST);
        assertEquals(0, flow[center]);
        assertEquals(0, flow[center + 1]);
        assertEquals(252, flow[center + 2] & 255);
        assertEquals(252, flow[center + 3] & 255);
    }
}
