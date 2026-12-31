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
