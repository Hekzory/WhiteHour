package dev.hekzory.whitehour.world;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.world.AirSearch.Cell.*;
import static dev.hekzory.whitehour.world.AirSearch.Route.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ShelterTest {
    private final BlockPos water = new BlockPos(-2, 70, 5);
    private final AirSearch search = new AirSearch(12);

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
