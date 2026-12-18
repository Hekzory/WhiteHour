package dev.hekzory.whitehour.world;

import static dev.hekzory.whitehour.world.AirSearch.Cell.*;
import static dev.hekzory.whitehour.world.AirSearch.Route.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AirSearchTest {
    private final AirSearch search = new AirSearch(10);

    @Test
    void mistRoundsCornersButStopsDeepUnderground() {
        AirSearch.Room passage = (x, y, z) -> {
            if (y != 0 || x < 0 || x > 3 || z < 0 || (z > 0 && x != 3)) return CLOSED;
            return z == 7 ? OUTSIDE : AIR;
        };
        assertEquals(OPEN, search.route(passage));
        assertEquals(SEALED, new AirSearch(9).route(passage));
    }

    @Test
    void overhangsAndSealedRoomsHaveDifferentResults() {
        assertEquals(OPEN, search.route((x, y, z) -> Math.abs(x) == 3 ? OUTSIDE : AIR));
        assertEquals(SEALED, search.route((x, y, z) -> Math.abs(x) == 3 ? CLOSED : AIR));
        assertEquals(OPEN, search.route((x, y, z) -> y == 2 ? OUTSIDE : AIR));
        assertEquals(SEALED, search.route((x, y, z) -> x != 0 && z != 0 ? OUTSIDE
                : x == 0 && z == 0 ? AIR : CLOSED));
    }

    @Test
    void draftThroughDoorOnlyIfItLeadsOutdoors() {
        assertEquals(DOOR, search.route((x, y, z) -> x == 1 ? OPEN_DOOR : x > 1 ? OUTSIDE : AIR));
        assertEquals(OPEN, search.route((x, y, z) -> x == 1 && y == 0 ? OPEN_DOOR : x > 1 ? OUTSIDE : AIR));
        assertEquals(SEALED, search.route((x, y, z) -> x == 1 ? OPEN_DOOR : AIR));
    }

    @Test
    void directExitNeedsOnePassButASeparateBreachStillWins() {
        int[] starts = {0};
        AirSearch.Room hallway = (x, y, z) -> {
            if (y != 0 || z != 0) return CLOSED;
            if (x == 0) starts[0]++;
            return x == 2 ? OPEN_DOOR : x == 3 ? OUTSIDE : AIR;
        };
        assertEquals(DOOR, search.route(hallway));
        assertEquals(1, starts[0]);
        assertEquals(new AirSearch.Opening(2, 0, 0), search.opening());
        assertEquals(OPEN, search.route((x, y, z) -> x == -6 ? OUTSIDE : hallway.sample(x, y, z)));
        assertEquals(new AirSearch.Opening(-5, 0, 0), search.opening());
        assertEquals(OPEN, search.route((x, y, z) -> OUTSIDE));
        assertNull(search.opening());
    }

    @Test
    void doorAndPorchRespectTheRemainingTravelDistance() {
        AirSearch.Room porch = (x, y, z) -> {
            if (y != 0 || z != 0 || x < 0) return CLOSED;
            return x == 2 ? OPEN_DOOR : x == 4 ? OUTSIDE : AIR;
        };
        assertEquals(SEALED, new AirSearch(2).route((x, y, z) -> {
            assertTrue(Math.abs(x) + Math.abs(y) + Math.abs(z) <= 2);
            return porch.sample(x, y, z);
        }));
        assertEquals(SEALED, new AirSearch(3).route(porch));
        assertEquals(DOOR, search.route(porch));
        assertEquals(new AirSearch.Opening(2, 0, 0), search.opening());
        assertEquals(SEALED, search.route((x, y, z) -> CLOSED));
        assertNull(search.opening());
    }

    @Test
    void graceFollowsRoomOccupantsUntilTheyStepOutside() {
        AirSearch.DoorGrace door = new AirSearch.DoorGrace();
        assertFalse(door.protectedAt(DOOR, 0, 100));
        assertTrue(door.protectedAt(SEALED, 1, 100));
        assertTrue(door.protectedAt(DOOR, 100, 100));
        assertFalse(door.protectedAt(DOOR, 101, 100));
        assertTrue(door.protectedAt(SEALED, 102, 100));
        assertFalse(door.protectedAt(OPEN, 103, 100));
        assertFalse(door.protectedAt(DOOR, 104, 100));
    }
}
