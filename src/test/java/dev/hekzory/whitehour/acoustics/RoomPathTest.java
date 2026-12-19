package dev.hekzory.whitehour.acoustics;

import dev.hekzory.whitehour.MistPattern;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.acoustics.RoomPath.*;
import static org.junit.jupiter.api.Assertions.*;

class RoomPathTest {
    private static final Vec3 EAR = new Vec3(0.5, 65.6, 0.5);
    private static final Vec3 FURNACE = new Vec3(12.5, 64.5, 0.5);

    @Test void soundsAcrossTheRoomStayClearEvenWhenTheSourceIsASolidBlock() {
        float outside = MistSound.WORLD.damping(1, MistPattern.DEEP, EAR.distanceTo(FURNACE));
        assertTrue(outside > 0);
        RoomPath path = trace(EAR, FURNACE, false, pos -> pos.getX() == 12 ? WALL : CLEAR);
        assertEquals(CLEAR, path);
        assertEquals(0, path.damping(1, outside));
        Vec3 foot = new Vec3(-5.3, 64, 0.2);
        assertEquals(CLEAR, trace(EAR, foot, false, pos -> pos.getY() < 64 ? WALL : CLEAR));
    }

    @Test void openingsRestoreTheOutdoorMixAndGlassCarriesMoreSoundThanAWall() {
        Vec3 yard = EAR.add(0, 0, -6);
        float outside = MistSound.STEP.damping(1, MistPattern.NORMAL, EAR.distanceTo(yard));
        RoomPath door = trace(EAR, yard, true, pos -> CLEAR);
        assertEquals(OPENING, door);
        assertEquals(outside, door.damping(1, outside));
        RoomPath window = trace(EAR, yard, true, pos -> pos.getZ() == -2 ? GLASS : CLEAR);
        RoomPath wall = trace(EAR, yard, true, pos -> pos.getZ() == -2 ? WALL : CLEAR);
        assertTrue(outside < window.damping(1, outside));
        assertTrue(window.damping(1, outside) < wall.damping(1, outside));
    }

    @Test void floorsSeparateRoomsAndAllEffectsReleaseWithTheFog() {
        assertEquals(WALL, trace(EAR, EAR.add(0, 4, 0), false, pos -> pos.getY() == 67 ? WALL : CLEAR));
        for (RoomPath path : RoomPath.values()) {
            assertEquals(0, path.damping(0, 0));
            assertTrue(path.damping(0.5f, 0) <= path.damping(1, 0));
            assertTrue(path.damping(1, 0.9f) <= 1);
        }
    }
}
