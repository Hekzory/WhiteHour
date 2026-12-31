package dev.hekzory.whitehour.render;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LightBudgetTest {
    private final LightBudget budget = new LightBudget();

    private LocalLights lamp(int x) {
        Vec3 pos = new Vec3(x, 0, 0);
        return new LocalLights(pos, pos, 3, 1, 1, 1, 1, Vec3.ZERO, 0, 0, 1);
    }

    private List<LocalLights> sample(List<LocalLights> lamps, Vec3 eye) {
        var visible = new ArrayList<LocalLights>();
        budget.select(lamps, eye, visible);
        assertTrue(visible.size() <= LightBudget.LIMIT);
        return visible;
    }

    @Test void switchingAroundTheBudgetBoundaryDoesNotBlink() {
        var lamps = new ArrayList<LocalLights>();
        for (int i = -10; i <= 10; i++) lamps.add(lamp(i));
        var left = new Vec3(-0.2, 0, 0);
        for (int t = 0; t < 5; t++) sample(lamps, left);
        var selected = sample(lamps, left);
        assertEquals(LightBudget.STEADY, selected.size());
        var right = new Vec3(0.2, 0, 0);
        assertTrue(sample(lamps, right).containsAll(selected));
        var moved = sample(lamps, new Vec3(3, 0, 0));
        assertTrue(moved.size() > selected.size());
        for (var light : moved) {
            assertEquals(selected.contains(lamp((int) light.center().x)) ? 1 : 0, light.intensity(0));
            assertTrue(Math.abs(light.intensity(1) - light.intensity(0)) < 0.21);
        }
    }

    @Test void aSingleOccludedTickReversesWithoutACutAndDisconnectDropsHistory() {
        var lamp = List.of(lamp(4));
        for (int t = 0; t < 5; t++) sample(lamp, Vec3.ZERO);
        var hidden = sample(List.of(), Vec3.ZERO).getFirst();
        assertEquals(0.9f, hidden.intensity(0.5f));
        var visible = sample(lamp, Vec3.ZERO).getFirst();
        assertEquals(hidden.intensity(1), visible.intensity(0));
        assertEquals(1, visible.intensity(1));
        budget.clear();
        assertTrue(sample(List.of(), Vec3.ZERO).isEmpty());
    }

    @Test void fadesBeforeEitherEdgeOfTheSearch() {
        assertEquals(1, LightBudget.range(new Vec3(21, 0, 0)));
        assertEquals(0.5f, LightBudget.range(new Vec3(25.5, 0, 0)));
        assertEquals(0, LightBudget.range(new Vec3(29, 0, 0)));
        assertEquals(0, LightBudget.range(new Vec3(0, -12, 0)));
    }
}
