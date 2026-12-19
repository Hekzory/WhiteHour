package dev.hekzory.whitehour.illusion;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LightDriftTest {
    @Test void lightRisesOnceAndDisappearsWithoutBlinkingOrWrapping() {
        var path = new LightDrift(Vec3.ZERO, new Vec3(1.7, 0, 0.86));
        for (int age = -2; age <= LightDrift.TICKS * 3; age++) {
            var glow = LightDrift.glow(age);
            if (age <= 0 || age >= LightDrift.TICKS) assertEquals(0, glow);
            else assertTrue(glow > 0 && glow <= 1);
            float change = glow - LightDrift.glow(age - 1);
            assertTrue(age <= LightDrift.TICKS / 2 ? change >= 0 : change <= 0);
            assertTrue(Math.abs(change) < 0.09);
            assertTrue(path.at(age).distanceTo(path.at(age - 1)) < 0.05);
        }
        assertEquals(1, LightDrift.glow(35));
    }
}
