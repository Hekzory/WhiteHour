package dev.hekzory.whitehour.world;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.world.MistSurface.*;
import static org.junit.jupiter.api.Assertions.*;

class MistSurfaceTest {
    private static byte[] window(int x0, int z0) {
        byte[] columns = new byte[STRIDE * STRIDE * 4];
        for (int row = 0; row < STRIDE; row++) {
            for (int col = 0; col < STRIDE; col++) {
                int x = x0 + col - BORDER, z = z0 + row - BORDER;
                int i = 4 * (row * STRIDE + col);
                int y = Math.floorMod(x - 32, 11) < 3 && Math.floorMod(z, 9) < 3 ? 76 : 70;
                columns[i] = columns[i + 1] = (byte) y;
                columns[i + 3] = 127;
            }
        }
        return columns;
    }

    @Test void allOverlappingTexelsMatchAfterAChunkShift() {
        for (int seed : new int[]{0, 60700}) {
            var origin = MistSurface.filter(window(-32, -32), seed);
            assertEquals(64 * 64 * 4, origin.heights().length);
            assertEquals(64 * 64 * 4, origin.currents().length);
            for (int dx : new int[]{-16, 0, 16}) {
                for (int dz : new int[]{-16, 0, 16}) {
                    if (dx == 0 && dz == 0) continue;
                    var moved = MistSurface.filter(window(-32 + dx, -32 + dz), seed);
                    assertOverlap(origin.heights(), moved.heights(), dx, dz);
                    assertOverlap(origin.currents(), moved.currents(), dx, dz);
                }
            }
        }
    }

    private static void assertOverlap(byte[] origin, byte[] moved, int dx, int dz) {
        int length = 4 * (SIDE - Math.abs(dx));
        for (int z = Math.max(0, dz); z < SIDE + Math.min(0, dz); z++) {
            int from = 4 * (z * SIDE + Math.max(0, dx));
            int to = from - 4 * (dz * SIDE + dx);
            assertTrue(Arrays.equals(origin, from, from + length, moved, to, to + length),
                    "shift (" + dx + ", " + dz + "), row " + z);
        }
    }

    @Test void aWallOutsideTheTextureStillBendsTheWind() {
        // At x = 28 the five-block probe for seed 0 lands at (32, 2), just outside x = -32..31.
        var columns = window(-32, -32);
        var field = MistSurface.filter(columns, 0);
        int target = 4 * (32 * SIDE + 60);
        assertEquals(52, field.currents()[target] & 255);
        // A one-column ridge must be filtered out at the same probe.
        int next = 4 * ((32 + 2 + BORDER) * STRIDE + 65 + BORDER);
        columns[next] = columns[next + 1] = 70;
        assertEquals(0, MistSurface.filter(columns, 0).currents()[target] & 255);
    }
}
