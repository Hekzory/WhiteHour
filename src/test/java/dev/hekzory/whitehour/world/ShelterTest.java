package dev.hekzory.whitehour.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.world.AirSearch.Cell.*;
import static dev.hekzory.whitehour.world.AirSearch.Route.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ShelterTest {
    private final BlockPos water = new BlockPos(-2, 70, 5);
    private final AirSearch search = new AirSearch(12);

    @Test void gaugeDistinguishesOpenGroundDoorGraceAndASeparateBreach() {
        assertEquals("whitehour.ward.sealed", new Shelter.Survey(SEALED, null, true, false).messageKey());
        assertEquals("whitehour.gauge.doorGrace", new Shelter.Survey(DOOR, water, true, false).messageKey());
        assertEquals("whitehour.gauge.door", new Shelter.Survey(DOOR, water, false, false).messageKey());
        assertEquals("whitehour.gauge.hatchGrace", new Shelter.Survey(DOOR, water, true, true).messageKey());
        assertEquals("whitehour.gauge.hatch", new Shelter.Survey(DOOR, water, false, true).messageKey());
        assertEquals("whitehour.gauge.breach", new Shelter.Survey(OPEN, water, false, false).messageKey());
        assertEquals("whitehour.ward.exposed", new Shelter.Survey(OPEN, null, false, false).messageKey());
    }

    @Test void noGaugeDraftThroughWallsOrUnloadedChunks() {
        var eye = Vec3.atCenterOf(water);
        var inlet = eye.add(5, 0, 0);
        var wall = water.east(3);
        var air = Shapes.empty();
        var solid = Shapes.block();
        assertNull(WardSystem.obstruction(null, eye, inlet, pos -> air));
        assertNotNull(WardSystem.obstruction(null, eye, inlet, pos -> pos.equals(wall) ? solid : air));
        assertNotNull(WardSystem.obstruction(null, eye, inlet, pos -> pos.equals(wall) ? null : air));
    }

    @Test void standingCrouchingAndSwimmingWithDryEyesUseTheAirOverWater() {
        for (double eye : new double[]{71.62, 71.27, 70.95}) {
            var origin = Shelter.airProbe(water, eye, 96, false, water::equals);
            assertEquals(water.above(), origin);
            assertEquals(OPEN, search.route((x, y, z) -> origin.getY() + y > 70 ? OUTSIDE : CLOSED));
            // Rising above the waterline in a flooded room still runs the ordinary roof and wall search.
            assertEquals(SEALED, search.route((x, y, z) -> origin.getY() + y <= 70 || y >= 2
                    || Math.abs(x) >= 3 || Math.abs(z) >= 3 ? CLOSED : AIR));
        }
    }

    @Test void dryPassengersAndSubmergedEyesKeepTheirUsualProbe() {
        var passenger = water.above();
        assertEquals(passenger, Shelter.airProbe(passenger, 72.5, 96, false, water::equals));
        assertEquals(water, Shelter.airProbe(water, 70.65, 96, true, water::equals));
        assertEquals(water.above(2), Shelter.airProbe(water, 72.6, 96, false, pos -> pos.getY() < 72));
        assertEquals(water, Shelter.airProbe(water, 71.62, 71, false, water::equals));
    }
}
