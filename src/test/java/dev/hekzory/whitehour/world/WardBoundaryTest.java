package dev.hekzory.whitehour.world;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WardBoundaryTest {
    private static final Identifier WORLD = Identifier.withDefaultNamespace("overworld");
    private static final BlockPos LAMP = new BlockPos(-14, 69, 23);

    @Test void fullRingSurvivesTransferEvenBeyondTheVanillaParticleRange() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (int radius : new int[]{1, 12, 30, 32}) {
                var ring = WardBoundary.trace(WORLD, LAMP, radius, point -> true);
                WardBoundary.CODEC.encode(buf, ring);
                var decoded = WardBoundary.CODEC.decode(buf);
                assertEquals(ring, decoded);
                assertFalse(buf.isReadable());
                var points = new ArrayList<Vec3>();
                decoded.forEachVisible(points::add);
                assertEquals(48, points.stream().distinct().count());
                for (var point : points) assertEquals(radius, point.distanceTo(Vec3.atCenterOf(LAMP)), 1e-9);
                if (radius == 32) {
                    assertEquals(23, points.stream().filter(p -> LAMP.east(3).closerToCenterThan(p, 32)).count());
                }
            }
        } finally {
            buf.release();
        }
    }

    @Test void onlyTheArcsWithLineOfSightAreEmitted() {
        var expected = new ArrayList<Vec3>();
        var ring = WardBoundary.trace(WORLD, LAMP, 12, point -> {
            if (point.x < LAMP.getX()) return false;
            expected.add(point);
            return true;
        });
        var actual = new ArrayList<Vec3>();
        ring.forEachVisible(actual::add);
        assertEquals(expected, actual);
        assertTrue(actual.size() > 0 && actual.size() < 48);
        assertEquals(0, WardBoundary.trace(WORLD, LAMP, 12, point -> false).mask());
        assertThrows(IllegalArgumentException.class, () -> new WardBoundary(WORLD, LAMP, 12, 1L << 48));
        assertThrows(IllegalArgumentException.class, () -> new WardBoundary(WORLD, LAMP, 33, 1L));
        assertThrows(IllegalArgumentException.class, () -> new WardBoundary(WORLD, LAMP, 0, 1L));
    }

    @Test void tiesAreBrokenBeforeSelectingTheNearestEightVisibleLights() {
        var lights = new ArrayList<BlockPos>();
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                if (x * x + z * z == 25) lights.add(new BlockPos(7 + x, 70, 7 + z));
            }
        }
        var expected = lights.stream().sorted().skip(1).limit(8).toList();
        var blocked = Collections.min(lights);
        var eye = new Vec3(7.5, 71.62, 7.5);
        for (int seed = 0; seed < 10; seed++) {
            Collections.shuffle(lights, new Random(seed));
            assertEquals(expected, WardSystem.nearestVisible(lights, eye, pos -> !pos.equals(blocked)));
        }
    }
}
