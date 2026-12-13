package dev.hekzory.whitehour.world;

import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.world.WardCharge.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WardChargeTest {
    @Test
    void canOnlyFinishDuringClearTime() {
        WardCharge charge = new WardCharge(-1);
        assertEquals(CHARGING, charge.update(true, 400, 60, false));
        assertEquals(CHARGING, charge.update(true, 400, 60, false));
        assertEquals(CHARGING, charge.update(true, 1599, 60, true));
        assertEquals(ACTIVE, charge.update(true, 1600, 60, true));
        assertEquals(ACTIVE, charge.update(true, 1600, 60, false));
    }

    @Test
    void unloadKeepsPreparationButBrokenBaseForgetsIt() {
        WardCharge charge = new WardCharge(-1);
        assertEquals(CHARGING, charge.update(true, 0, 60, true));
        charge = new WardCharge(charge.deadline());
        assertEquals(ACTIVE, charge.update(true, 1600, 60, false));
        assertEquals(IDLE, charge.update(false, 1600, 60, false));
        assertEquals(CHARGING, charge.update(true, 1600, 60, false));
        assertEquals(CHARGING, charge.update(true, 1650, 60, true));
    }

    @Test
    void instantPreparationStillNeedsClearWeather() {
        WardCharge charge = new WardCharge(-1);
        assertEquals(CHARGING, charge.update(true, 200, 0, false));
        assertEquals(ACTIVE, charge.update(true, 201, 0, true));
    }
}
