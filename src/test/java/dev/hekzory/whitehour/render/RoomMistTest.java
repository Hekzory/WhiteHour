package dev.hekzory.whitehour.render;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.render.RoomMist.OUTSIDE;
import static dev.hekzory.whitehour.render.RoomMist.advance;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        assertEquals(open.fill() + 1f / 60, advance(open, EYE, false, PORCH).fill());
    }

    @Test void airThickensDuringDoorGraceAndContinuesAfterProtectionEnds() {
        var room = advance(null, EYE, true, null);
        room = advance(room, EYE, true, DOOR);
        assertEquals(1, room.draft());
        for (int i = 1; i < 60; i++) room = advance(room, EYE, true, DOOR);
        assertEquals(1, room.plume());
        assertEquals(0.5f, room.fill(), 0.0001f);
        assertEquals(0, room.draft());
        for (int i = 60; i < 100; i++) room = advance(room, EYE, true, DOOR);
        assertEquals(5f / 6, room.fill(), 0.0001f);
        var expired = advance(room, EYE, false, DOOR);
        assertEquals(room.fill(), expired.sample(room, 0).fill());
        assertEquals(room.fill() + 1f / 60, expired.fill());
        room = expired;
        for (int i = 1; i < 20; i++) room = advance(room, EYE, false, DOOR);
        assertEquals(1, room.fill());
        var closed = advance(room, EYE, true, null);
        assertEquals(1 - 1f / 80, closed.fill());
        assertEquals(1, closed.sample(room, 0).fill());
        for (int i = 0; i < 80; i++) closed = advance(closed, EYE, true, null);
        assertEquals(0, closed.fill());
        assertNull(closed.opening());
    }

    @Test void brieflyOpeningFromInsideLeavesOnlyALittleMist() {
        var room = advance(OUTSIDE, EYE, true, null);
        for (int i = 0; i < 10; i++) room = advance(room, EYE, true, DOOR);
        assertTrue(room.fill() > 0 && room.fill() < 0.1f);
        for (int i = 0; i < 7; i++) room = advance(room, EYE, true, null);
        assertEquals(0, room.fill());
        // The small plume at the threshold takes longer to disperse.
        assertTrue(room.plume() > 0);
    }

    @Test void hiddenOpenDoorAdmitsMistWithoutDrawingAPlumeThroughTheWall() {
        var hidden = new RoomMist.Inlet(DOOR.at(), true, Direction.SOUTH, false, DOOR.drop());
        var room = advance(OUTSIDE, EYE, true, null);
        for (int i = 0; i < 60; i++) room = advance(room, EYE, true, hidden);
        assertEquals(0, room.plume());
        assertEquals(0.5f, room.fill(), 0.0001f);
        var visible = advance(room, EYE, true, DOOR);
        assertEquals(0, visible.draft());
        assertTrue(visible.plume() > 0);
        assertTrue(visible.fill() > room.fill());
    }

    @Test void farWallKeepsTheVisibleThresholdWhileTheAirAroundThePlayerClears() {
        var room = advance(OUTSIDE, EYE, false, DOOR);
        for (int i = 0; i < 60; i++) room = advance(room, EYE, false, DOOR);
        var back = EYE.add(0, 0, 8);
        for (int i = 0; i < 120; i++) room = advance(room, back, true, DOOR, true);
        assertTrue(room.trackedDoor());
        assertEquals(1, room.plume());
        assertEquals(0, room.fill());
        assertEquals(0, room.draft());
        var approach = advance(room, EYE, true, DOOR);
        assertEquals(0, approach.draft());
        assertTrue(approach.fill() > 0);
        // When the door closes or disappears, only existing wisps can linger.
        var closed = advance(room, back, true, null);
        assertFalse(closed.trackedDoor());
        assertTrue(closed.plume() < room.plume());
        for (int i = 0; i < 56; i++) closed = advance(closed, back, true, null);
        assertNull(closed.opening());
    }

    @Test void anInteriorDoorHasNoClearPathToTheOutside() {
        var outside = DOOR.at().north(5);
        assertTrue(RoomMist.retain(DOOR, EYE, pos -> pos.equals(outside)
                ? InletGeometry.Cell.OUTDOORS : InletGeometry.Cell.COVERED));
        for (var obstruction : new InletGeometry.Cell[]{InletGeometry.Cell.UNKNOWN, InletGeometry.Cell.WALL}) {
            assertFalse(RoomMist.retain(DOOR, EYE, pos -> pos.equals(outside) ? InletGeometry.Cell.OUTDOORS
                    : pos.equals(DOOR.at().north(2)) ? obstruction : InletGeometry.Cell.COVERED));
        }
        assertFalse(RoomMist.retain(DOOR, EYE, pos -> InletGeometry.Cell.COVERED));
    }

    @Test void onlyAPresentOpenVisibleDoorCanLingerOnItsInteriorSide() {
        var closed = new RoomMist.Inlet(DOOR.at(), false, Direction.SOUTH, false, 0);
        var hidden = new RoomMist.Inlet(DOOR.at(), true, Direction.SOUTH, false, 0);
        assertFalse(RoomMist.retain(null, EYE, pos -> InletGeometry.Cell.OUTDOORS));
        assertFalse(RoomMist.retain(closed, EYE, pos -> InletGeometry.Cell.OUTDOORS));
        assertFalse(RoomMist.retain(hidden, EYE, pos -> InletGeometry.Cell.OUTDOORS));
        assertFalse(RoomMist.retain(DOOR, EYE.add(0, 0, -4), pos -> InletGeometry.Cell.OUTDOORS));
    }

    @Test void anUnorientedDoorCannotProveAPorchCrossing() {
        var hidden = new RoomMist.Inlet(DOOR.at(), true, null, false, 0);
        var room = advance(OUTSIDE, EYE, true, null);
        var porch = advance(room, EYE.add(0, 0, -4), false, PORCH);
        assertEquals(2f / 60, advance(porch, EYE, false, hidden).fill());
        assertFalse(RoomMist.retain(hidden, EYE, pos -> InletGeometry.Cell.OUTDOORS));
    }

    @Test void returningFromAPorchWithoutAnUnroofedSnapshotDoesNotImportOutdoorMist() {
        var room = advance(OUTSIDE, EYE, true, null);
        for (int i = 0; i < 26; i++) room = advance(room, EYE.add(0, 0, -4), false, PORCH);
        // The server may continue to report the porch after crossing the door.
        for (int i = 0; i < 4; i++) room = advance(room, EYE, false, PORCH);
        var entered = advance(room, EYE, false, DOOR);
        assertEquals(1f / 60, entered.fill());
        assertEquals(entered.fill(), entered.sample(room, 0).fill());
        assertEquals(0, entered.draft());
    }

    @Test void realBreachStartsFillingEvenUnderACoveredPorch() {
        var room = advance(OUTSIDE, EYE, true, null);
        // Here the same porch edge is the server's shortest path through a broken window.
        var breached = advance(room, EYE, false, PORCH);
        assertEquals(1f / 60, breached.fill());
        assertEquals(0, breached.sample(room, 0).fill());
        assertEquals(0, advance(breached, EYE.add(0, 0, 60), true, null).fill());
        // Changing the route while already indoors preserves the admitted air.
        assertEquals(2f / 60, advance(breached, EYE, false, DOOR).fill());
    }
}
