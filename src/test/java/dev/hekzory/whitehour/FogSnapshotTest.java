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
    private FogSnapshot fog(int visibility) {
        return new FogSnapshot(Identifier.withDefaultNamespace("overworld"), 96, 72, visibility,
                1, 0.8f, 0.6f, false, true, 12, List.of(new BlockPos(3, 74, -9)));
    }

    @Test void serverVisibilitySurvivesTransferAlongsideExposureAndWardPositions() {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (int range : new int[]{12, 50, 96}) {
                var sent = fog(range);
                FogSnapshot.CODEC.encode(buf, sent);
                assertEquals(sent, FogSnapshot.CODEC.decode(buf));
                assertFalse(buf.isReadable());
            }
        } finally {
            buf.release();
        }
    }

    @Test void bothEndsRejectUnsupportedVisibility() {
        var config = new ServerConfig();
        assertEquals(50, config.visibilityBlocks);
        for (int invalid : new int[]{11, 97}) {
            config.visibilityBlocks = invalid;
            assertThrows(IllegalArgumentException.class, config::validate);
            assertThrows(IllegalArgumentException.class, () -> fog(invalid));
        }
    }
}
