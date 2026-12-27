package dev.hekzory.whitehour;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FogSnapshotTest {
    private FogSnapshot fog(int visibility, MistPattern pattern, int windSeed) {
        return new FogSnapshot(Identifier.withDefaultNamespace("overworld"), 96, 72, visibility,
                1, 0.8f, 0.6f, false, visibility == 12, true, 12, List.of(new BlockPos(3, 74, -9)),
                visibility == 12 ? null : new BlockPos(-1, 70, 5), 5000000000L, 2400, 0.25f, Phase.WARNING, 0.6f, pattern, windSeed);
    }

    @Test void serverVisibilitySurvivesTransferAlongsideExposureAndWardPositions() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (MistPattern pattern : MistPattern.values()) {
                for (int range : new int[]{12, 50, 96}) {
                    var sent = fog(range, pattern, range == 12 ? 0 : 65535);
                    FogSnapshot.CODEC.encode(buf, sent);
                    assertEquals(sent, FogSnapshot.CODEC.decode(buf));
                    assertFalse(buf.isReadable());
                }
            }
        } finally {
            buf.release();
        }
    }

    @Test void clockUsesTransitionProgressEvenAfterAnExtension() {
        var snapshot = fog(50, MistPattern.NORMAL, 0);
        assertEquals(0.4f, snapshot.dial(snapshot.phaseEndsAt() - snapshot.phaseTicks()), 1e-6);
    }

    @Test void gaugeUsesBodyProtectionEvenWhenEyeLevelLampsDisagree() {
        var lights = java.util.stream.IntStream.range(0, 8).mapToObj(x -> new BlockPos(x, 64, 0)).toList();
        for (Phase phase : new Phase[]{Phase.WARNING, Phase.WHITEOUT, Phase.RETREAT}) {
            for (boolean warded : new boolean[]{true, false}) {
                var fog = new FogSnapshot(Identifier.withDefaultNamespace("overworld"), 96, 72, 50,
                        0.6f, 0.8f, 0, false, warded, true, 12, warded ? List.of() : lights,
                        null, 2400, 2400, 0, phase, 0, MistPattern.NORMAL, 0);
                assertEquals(0, fog.gauge(96, 0.6f));
                float expected = phase == Phase.WHITEOUT ? 0.8f : 0.6f;
                assertEquals(warded ? 0 : expected, fog.gauge(64, 0.6f));
            }
        }
    }

    @Test void bothEndsRejectUnsupportedVisibility() {
        var config = new ServerConfig();
        assertEquals(50, config.visibilityBlocks);
        for (int invalid : new int[]{11, 97}) {
            config.visibilityBlocks = invalid;
            assertThrows(IllegalArgumentException.class, config::validate);
            assertThrows(IllegalArgumentException.class, () -> fog(invalid, MistPattern.NORMAL, 0));
        }
    }

    @Test void rejectWindSeedsThatWouldTruncateOnTheWire() {
        assertThrows(IllegalArgumentException.class, () -> fog(50, MistPattern.NORMAL, -1));
        assertThrows(IllegalArgumentException.class, () -> fog(50, MistPattern.NORMAL, 65536));
        assertThrows(IllegalArgumentException.class, () -> fog(50, null, 0));
    }

    @Test void rejectInvalidPhaseProgressAndPatternOnTheWire() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            FogSnapshot.CODEC.encode(buf, fog(50, MistPattern.NORMAL, 0));
            // The final fields are phase, progress, pattern and the two-byte wind seed.
            int phase = buf.writerIndex() - 8;
            buf.setByte(phase, 255);
            assertThrows(IllegalArgumentException.class, () -> FogSnapshot.CODEC.decode(buf));
            buf.setByte(phase, Phase.WARNING.ordinal());
            for (float invalid : new float[]{-0.1f, 1.1f, Float.NaN}) {
                buf.readerIndex(0);
                buf.setFloat(phase - 4, invalid);
                assertThrows(IllegalArgumentException.class, () -> FogSnapshot.CODEC.decode(buf));
                buf.setFloat(phase - 4, 0.25f);
                buf.readerIndex(0);
                buf.setFloat(phase + 1, invalid);
                assertThrows(IllegalArgumentException.class, () -> FogSnapshot.CODEC.decode(buf));
                buf.setFloat(phase + 1, 0.6f);
            }
            buf.readerIndex(0);
            buf.setByte(phase + 5, 255);
            assertThrows(IllegalArgumentException.class, () -> FogSnapshot.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }
}
