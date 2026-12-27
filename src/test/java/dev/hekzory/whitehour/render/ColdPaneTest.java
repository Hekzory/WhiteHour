package dev.hekzory.whitehour.render;

import java.util.ArrayList;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ColdPaneTest {
    private static ArrayList<ColdPane> window() {
        var panes = new ArrayList<ColdPane>();
        for (int x : new int[]{2, 1, 3, 0, 4}) {
            for (int y = 2; y >= 0; y--) panes.add(new ColdPane(new Vec3(x, y, 0), true, 1, 1));
        }
        return panes;
    }

    @Test void aFiveByThreeWindowConsumesOnlyOneSlot() {
        var rectangles = ColdPane.mergeAndLimit(window(), Vec3.ZERO);
        assertEquals(1, rectangles.size());
        assertEquals(new ColdPane(Vec3.ZERO, true, 5, 3), rectangles.getFirst());
    }

    @Test void holesCornersAndDifferentGlassThicknessesStaySeparate() {
        var panes = window();
        panes.remove(new ColdPane(new Vec3(2, 1, 0), true, 1, 1));
        panes.add(new ColdPane(new Vec3(5, 0, 0), false, 1, 1));
        panes.add(new ColdPane(new Vec3(5, 0, 0.4375), true, 1, 1));
        var expected = new ArrayList<>(panes);
        for (var pane : ColdPane.mergeAndLimit(panes, Vec3.ZERO)) {
            for (int x = 0; x < pane.width(); x++) {
                for (int y = 0; y < pane.height(); y++) {
                    var face = pane.face().add(pane.acrossX() ? x : 0, y, pane.acrossX() ? 0 : x);
                    assertTrue(expected.remove(new ColdPane(face, pane.acrossX(), 1, 1)));
                }
            }
        }
        assertTrue(expected.isEmpty());
    }

    @Test void keepTheNearestRectanglesEvenWhenTheirOriginIsFartherAway() {
        var panes = new ArrayList<ColdPane>();
        for (int x = -2; x <= 1; x++) {
            for (int z = 2; z <= 4; z++) panes.add(new ColdPane(new Vec3(x * 2, 0, z), true, 1, 1));
        }
        for (int z = -6; z <= 0; z++) panes.add(new ColdPane(new Vec3(1, 0, z), false, 1, 1));
        var closest = ColdPane.mergeAndLimit(panes, Vec3.ZERO);
        assertEquals(ColdPane.LIMIT, closest.size());
        assertEquals(new ColdPane(new Vec3(1, 0, -6), false, 7, 1), closest.getFirst());
        assertFalse(closest.contains(new ColdPane(new Vec3(-4, 0, 4), true, 1, 1)));
    }
}
