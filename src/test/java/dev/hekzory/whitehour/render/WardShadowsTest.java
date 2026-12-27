package dev.hekzory.whitehour.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WardShadowsTest {
    @Test void retainedLampsKeepTheirPlaceEvenWhenTheirNeighbourKeepsChanging() {
        long[] checked = new long[8];
        for (long tick = 1; tick <= 28; tick++) {
            checked[7] = tick; // A new lamp already sampled on arrival.
            int due = WardShadows.oldestDue(checked, tick - 1, tick);
            assertEquals((tick - 1) % 7, due);
            assertTrue(tick - checked[due] <= 7);
            checked[due] = tick;
        }
    }

    @Test void selectByAgeAfterReorderingAndKeepTheSmallGroupCadence() {
        assertEquals(2, WardShadows.oldestDue(new long[]{50, 47, 44, 48}, 49, 50));
        assertEquals(-1, WardShadows.oldestDue(new long[]{48, 46}, 48, 49));
        assertEquals(1, WardShadows.oldestDue(new long[]{48, 46}, 48, 50));
        assertEquals(-1, WardShadows.oldestDue(new long[]{50}, 50, 53));
        assertEquals(0, WardShadows.oldestDue(new long[]{50}, 50, 54));
        assertEquals(0, WardShadows.oldestDue(new long[]{43}, 49, 50));
        assertEquals(-1, WardShadows.oldestDue(new long[]{43}, 50, 50));
    }
}
