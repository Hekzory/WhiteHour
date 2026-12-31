package dev.hekzory.whitehour.render;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.render.RoomMist.OUTSIDE;
import static dev.hekzory.whitehour.render.RoomMist.advance;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomMistTest {
    private static final Vec3 EYE = new Vec3(0.5, 71.62, 421.5);
    private static final RoomMist.Inlet DOOR = new RoomMist.Inlet(
            new BlockPos(0, 70, 420), true, Direction.SOUTH, true, 0.1f);
    private static final RoomMist.Inlet PORCH = new RoomMist.Inlet(
            new BlockPos(0, 70, 416), false, null, false, 0);

    @Test void sealedRoomDoesNotInheritThePorchBetweenServerSamples() {
        var porch = advance(OUTSIDE, EYE, false, PORCH);
        assertEquals(1, porch.fill());
        var room = advance(porch, EYE, true, null);
        assertEquals(0, room.sample(porch, 0).fill());
        assertNull(room.opening());
    }

    @Test void quickEntryOnlyLeavesMistAdmittedThroughTheDoor() {
        var porch = advance(OUTSIDE, EYE, false, PORCH);
        var room = advance(porch, EYE, false, DOOR);
        assertEquals(1f / 60, room.fill());
        assertEquals(room.fill(), room.sample(porch, 0).fill());
        assertEquals(0, room.draft());
        for (int i = 1; i < 10; i++) room = advance(room, EYE, false, DOOR);
        room = advance(room, EYE, true, null);
        assertTrue(room.fill() > 0 && room.fill() < 0.17f);
        assertTrue(room.plume() > 0);
        for (int i = 0; i < 22; i++) room = advance(room, EYE, true, null);
        assertEquals(0, room.fill());
        assertNull(room.opening());
    }

    @Test void leavingToAStillCoveredPorchEndsTheRoomHistory() {
        var room = advance(OUTSIDE, EYE, true, null);
        var open = advance(room, EYE, true, DOOR);
        var porch = advance(open, EYE.add(0, 0, -3), false, PORCH);
        assertEquals(1, porch.fill());
        assertEquals(1f / 60, advance(porch, EYE, false, DOOR).fill());
        // A new route on the interior side is a breach and must still fill.
        assertEquals(1f / 60, advance(open, EYE, false, PORCH).fill());
    }

    @Test void residentKeepsDoorGraceThenTheRoomFillsAndSettles() {
        var room = advance(null, EYE, true, null);
        room = advance(room, EYE, true, DOOR);
        assertEquals(1, room.draft());
        for (int i = 1; i < 100; i++) room = advance(room, EYE, true, DOOR);
        assertEquals(1, room.plume());
        assertEquals(0, room.fill());
        assertEquals(0, room.draft());
        for (int i = 0; i < 61; i++) room = advance(room, EYE, false, DOOR);
        assertEquals(1, room.fill());
        var closed = advance(room, EYE, true, null);
        assertEquals(1 - 1f / 80, closed.fill());
        assertEquals(1, closed.sample(room, 0).fill());
        for (int i = 0; i < 80; i++) closed = advance(closed, EYE, true, null);
        assertEquals(0, closed.fill());
        assertNull(closed.opening());
    }

    @Test void realBreachStartsFillingEvenUnderACoveredPorch() {
        var room = advance(OUTSIDE, EYE, true, null);
        // Here the same porch edge is the server's shortest path through a broken window.
        var breached = advance(room, EYE, false, PORCH);
        assertEquals(1f / 60, breached.fill());
        assertEquals(0, breached.sample(room, 0).fill());
        assertEquals(0, advance(breached, EYE.add(0, 0, 60), true, null).fill());
    }
}
