package dev.hekzory.whitehour.render;

import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.world.MistSurface.BORDER;
import static dev.hekzory.whitehour.world.MistSurface.STRIDE;
import static org.junit.jupiter.api.Assertions.*;

class RoofMapTest {
    private static byte[] columns(int x, int z, boolean flat) {
        byte[] columns = new byte[STRIDE * STRIDE * 4];
        for (int row = 0; row < STRIDE; row++) {
            for (int col = 0; col < STRIDE; col++) {
                int i = 4 * (row * STRIDE + col);
                int y = flat ? 70 : 70 + Math.floorMod((x + col) / 4 + (z + row) / 3, 5);
                columns[i] = columns[i + 1] = (byte) y;
                columns[i + 3] = 127;
            }
        }
        return columns;
    }

    @Test void clearPrefixEndsBeforeTheFirstHoleEvenAtACorner() {
        var data = columns(0, 0, true);
        for (int z = 20; z < 28; z++) {
            for (int x = 20; x < 29; x++) {
                if (x != 28 || z != 26) data[4 * ((z + BORDER) * STRIDE + x + BORDER)] = (byte) 132;
            }
        }
        var map = RoofMap.filtered(-32, -57, 48, 0, data, null);
        assertEquals(new RoofMap.Cover(20, 20, 28, 25, 130), map.cover(-7.5, 71.62, 70.5));
        assertNull(map.cover(-7.5, 74.91, 70.5));
        assertNull(map.cover(-4, 71, 74));
        assertNull(map.cover(-32.01, 71, 70));
        assertNull(map.cover(-7.5, 71, 112));
    }

    @Test void everyColumnInTheFastPathHasThePromisedClearance() {
        var map = RoofMap.filtered(0, 0, 0, 0, columns(0, 0, false), null);
        for (int z = 0; z < RoofMap.SIDE; z++) {
            for (int x = 0; x < RoofMap.SIDE; x++) {
                var box = map.cover(x + 0.5, 69.5, z + 0.5);
                assertTrue(box.left() <= x && box.right() >= x && box.near() <= z && box.far() >= z);
                for (int row = box.near(); row <= box.far(); row++) {
                    for (int col = box.left(); col <= box.right(); col++) {
                        assertTrue((map.heights()[4 * (row * RoofMap.SIDE + col)] & 255) >= box.top());
                    }
                }
            }
        }
    }

    @Test void recenteringUploadsFreshTexturesButKeepsTheWorldHistory() {
        var old = RoofMap.filtered(0, 0, 0, 0, columns(0, 0, false), null);
        for (int dx : new int[]{-16, 0, 16}) {
            for (int dz : new int[]{-16, 0, 16}) {
                var moved = RoofMap.filtered(dx, 0, dz, 0, columns(dx, dz, false), old);
                assertSame(old.continuity(), moved.continuity());
                if (dx == 0 && dz == 0) {
                    assertSame(old, moved);
                } else {
                    assertNotSame(old.heights(), moved.heights());
                    assertNotSame(old.currents(), moved.currents());
                }
            }
        }
    }

    @Test void editsAtEveryCornerOfTheOverlapBreakHistory() {
        var old = RoofMap.filtered(0, 0, 0, 0, columns(0, 0, false), null);
        for (int x : new int[]{0, 47}) {
            for (int z : new int[]{16, 63}) {
                var data = columns(16, -16, false);
                data[4 * ((z + BORDER) * STRIDE + x + BORDER) + 2] = (byte) 255;
                var edited = RoofMap.filtered(16, 0, -16, 0, data, old);
                assertNotSame(old.continuity(), edited.continuity());
            }
        }
    }

    @Test void changedWindInTheOverlapInvalidatesEvenWhenTheNewWallIsOutsideIt() {
        var old = RoofMap.filtered(0, 0, 0, 0, columns(0, 0, true), null);
        var data = columns(16, 0, true);
        // New wall at world X 65..67. Its airflow reaches X 62, inside the old 0..63 texture.
        for (int x = 65; x <= 67; x++) {
            for (int z = 20; z <= 22; z++) {
                int i = 4 * ((z + BORDER) * STRIDE + x - 16 + BORDER);
                data[i] = data[i + 1] = 76;
            }
        }
        var moved = RoofMap.filtered(16, 0, 0, 0, data, old);
        assertNotEquals(0, moved.currents()[4 * (19 * RoofMap.SIDE + 62 - 16)]);
        assertNotSame(old.continuity(), moved.continuity());
    }

    @Test void equalTerrainInAnotherWorldOrAfterACutCannotCarryHistory() {
        var data = columns(0, 0, true);
        var old = RoofMap.filtered(0, 0, 0, 0, data, null);
        assertNotSame(old.continuity(), RoofMap.filtered(0, 0, 0, 0, data, null).continuity());
        assertNotSame(old.continuity(), RoofMap.filtered(32, 0, 0, 0, data, old).continuity());
        assertNotSame(old.continuity(), RoofMap.filtered(0, 32, 0, 0, data, old).continuity());
        assertNotSame(old.continuity(), RoofMap.filtered(0, 0, 0, 1, data, old).continuity());
        data[4 * (20 * STRIDE + 20) + 2] = (byte) 255;
        assertNotSame(old.continuity(), RoofMap.filtered(0, 0, 0, 0, data, old).continuity());
    }
}
