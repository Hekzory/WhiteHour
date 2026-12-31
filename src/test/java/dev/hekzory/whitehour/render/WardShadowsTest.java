package dev.hekzory.whitehour.render;

import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WardShadowsTest {
    @Test void hidingTheWickBehindAPostPreservesTheNearbyShadowField() {
        var gate = new BlockPos(-2, 71, 12);
        var active = List.of(gate);
        assertEquals(active, WardShadows.fields(active, active));
        assertEquals(active, WardShadows.fields(List.of(), active));
        assertTrue(WardShadows.fields(List.of(), List.of()).isEmpty());
    }

    @Test void indirectFieldsNeverDisplaceGaugeSourcesOrOverflowTheAtlas() {
        var direct = java.util.stream.IntStream.range(0, 7).mapToObj(x -> new BlockPos(x, 71, 0)).toList();
        var near = new BlockPos(0, 72, 1);
        var fields = WardShadows.fields(direct, List.of(direct.getFirst(), near, near.south()));
        assertEquals(8, fields.size());
        assertEquals(direct, fields.subList(0, 7));
        assertEquals(near, fields.getLast());
    }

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
