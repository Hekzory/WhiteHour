package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.InstrumentReading.Source;
import dev.hekzory.whitehour.WhiteHour;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

final class MistClock extends Item {
    MistClock(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer server) {
            boolean enabled = WhiteHour.enabled(level);
            String key = enabled ? "whitehour.clock." + WhiteHour.phase() : "whitehour.ward.outside";
            WardSystem.send(server, Source.CLOCK, hand, player.blockPosition(), null,
                    Component.translatable(key), Component.empty(), enabled ? level.getGameTime() + WhiteHour.clockTicks() : 0);
        }
        return InteractionResult.SUCCESS;
    }
}
