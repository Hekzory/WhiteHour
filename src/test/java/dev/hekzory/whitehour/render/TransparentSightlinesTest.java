package dev.hekzory.whitehour.render;

import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransparentSightlinesTest {
    private final TransparentSightlines mask = new TransparentSightlines();

    @Test void protectOnlyPossibleBackdropsAndResetBetweenFrames() {
        var eye = new Vec3(8, 71.62, 8);
        var view = MistHorizon.at(50, 96, 72, 1, eye.y).view(eye, 0);
        mask.include(view, 32, 64, 0);
        assertFalse(mask.full());
        assertFalse(mask.hides(view, 96, 64, 0));
        assertTrue(mask.hides(view, -96, 64, 0));
        assertTrue(mask.hides(view, 0, 64, 96));
        mask.include(view, 0, 64, 0);
        assertTrue(mask.full());
        assertFalse(mask.hides(view, -96, 64, 0));
        mask.clear();
        assertFalse(mask.full());
        mask.include(view, 80, 64, 0);
        assertTrue(mask.hides(view, 96, 64, 0));
        assertFalse(mask.hides(view, 32, 64, 0));
    }

    @Test void neverDropTheBackgroundOfANearTransparentSurface() {
        var random = new Random(2178);
        for (int i = 0; i < 10_000; ++i) {
            var eye = new Vec3(random.nextDouble(-40, 40), 71.62, random.nextDouble(-40, 40));
            var view = MistHorizon.at(50, 96, 72, 1, eye.y).view(eye, 0);
            double angle = random.nextDouble(2 * Math.PI);
            double near = random.nextDouble(1, 60), far = random.nextDouble(110, 185);
            int x = section(eye.x + far * Math.cos(angle)), z = section(eye.z + far * Math.sin(angle));
            assertTrue(view.hides(x, 64, z));
            mask.clear();
            mask.include(view, section(eye.x + near * Math.cos(angle)), 64, section(eye.z + near * Math.sin(angle)));
            assertFalse(mask.hides(view, x, 64, z));
        }
    }

    private static int section(double value) {
        return (int) Math.floor(value / 16) * 16;
    }
}
