package dev.hekzory.whitehour.render;

import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MistHorizonTest {
    private final Vec3 eye = new Vec3(0.5, 71.62, 0.5);
    private final MistHorizon full = MistHorizon.at(50, 96, 72, 1, eye.y);

    @Test void onlyOpaqueAirCanHideGeometry() {
        assertEquals(60, full.end(), 0.0001);
        assertEquals(1, full.amount());
        assertEquals(24, MistHorizon.at(12, 96, 72, 1, eye.y).end());
        assertEquals(115.2, MistHorizon.at(96, 96, 72, 1, eye.y).end(), 0.0001);
        assertEquals(MistHorizon.CLEAR, MistHorizon.at(50, 96, 72, 0.65f, eye.y));
        assertEquals(MistHorizon.CLEAR, MistHorizon.at(50, 96, 72, 1, 88));
        for (var partial : new MistHorizon[]{MistHorizon.at(50, 96, 72, 0.8f, eye.y),
                MistHorizon.at(50, 96, 72, 1, 83)}) {
            assertTrue(partial.amount() > 0 && partial.amount() < 1);
            assertNull(partial.view(eye, 0));
        }
    }

    @Test void keepNearbyFacesAndHilltopsButSkipHiddenGround() {
        var view = full.view(eye, 0);
        assertFalse(view.hides(0, 64, 64));
        assertTrue(view.hides(0, 64, 80));
        assertFalse(view.hides(0, 80, 80));
        assertTrue(view.hides(0, 80, 144));
        assertFalse(view.hides(0, 112, 144));
        assertFalse(full.view(eye, 80).hides(0, 64, 80));
        assertTrue(view.hides(-96, 64, -16));
    }

    @Test void hiddenBoxesStayInsideOpaquePathsWithBobbingAndModelOverhang() {
        var random = new Random(4125);
        int hidden = 0;
        for (int i = 0; i < 10_000; ++i) {
            var camera = new Vec3(random.nextDouble(-16, 16), random.nextDouble(50, 80), random.nextDouble(-16, 16));
            var fog = MistHorizon.at(random.nextInt(12, 97), 96, 72, random.nextFloat(0.91f, 1), camera.y);
            double rim = random.nextDouble(0, 89);
            var view = fog.view(camera, rim);
            int x = random.nextInt(-12, 13) * 16;
            int y = random.nextInt(2, 9) * 16;
            int z = random.nextInt(-12, 13) * 16;
            if (!view.hides(x, y, z)) continue;
            hidden++;
            for (int j = 0; j < 8; ++j) {
                var origin = camera.add(random.nextDouble(-1, 1), random.nextDouble(-1, 1), random.nextDouble(-1, 1));
                var ray = new Vec3(x - 1 + (j & 1) * 18, y - 1 + (j >> 1 & 1) * 18,
                        z - 1 + (j >> 2) * 18).subtract(origin);
                double limit = Math.max(fog.end(), rim + 8);
                assertTrue(ray.length() >= limit + 4);
                assertTrue(origin.y + Math.max(0, ray.normalize().y) * limit <= fog.top());
            }
        }
        assertTrue(hidden > 2000);
    }
}
