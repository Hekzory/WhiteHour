package dev.hekzory.whitehour;

import dev.hekzory.whitehour.InstrumentReading.Source;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InstrumentReadingTest {
    @Test void readingsPreserveTheirTargetTranslationAndExactDeadline() {
        // Minecraft's component codec references the built-in dialog registry.
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var source : Source.values()) {
                var origin = new BlockPos(25, 70, -3);
                var reading = new InstrumentReading(Identifier.withDefaultNamespace("overworld"), source,
                        source.placed() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND,
                        origin, source == Source.GAUGE ? origin.west() : null,
                        Component.translatable("whitehour.ward.base", Component.translatable("block.minecraft.stone_bricks")),
                        Component.translatable("whitehour.ward.exposed"), source == Source.POST ? 0 : 5000000001L);
                InstrumentReading.CODEC.encode(buf, reading);
                assertEquals(reading, InstrumentReading.CODEC.decode(buf));
                assertFalse(buf.isReadable());
            }
        } finally {
            buf.release();
        }
    }

    @Test void clearWeatherIncludesTheConfiguredWarningEvenInTheLastFractionOfASecond() {
        var old = WhiteHour.weather;
        try {
            var config = WhiteHour.config();
            WhiteHour.weather = new Weather(config);
            WhiteHour.weather.remaining = 3;
            assertEquals(3 + config.warningSeconds * 20, WhiteHour.clockTicks());
            for (var phase : new Phase[]{Phase.WARNING, Phase.WHITEOUT, Phase.RETREAT}) {
                WhiteHour.weather.enter(phase, config);
                WhiteHour.weather.remaining = 1;
                assertEquals(1, WhiteHour.clockTicks());
            }
        } finally {
            WhiteHour.weather = old;
        }
    }
}
