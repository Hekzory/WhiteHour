package dev.hekzory.whitehour.world;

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
            if (WhiteHour.enabled(level)) {
                String phase = WhiteHour.phase();
                int remaining = switch (phase) {
                    case "clear", "warning" -> WhiteHour.secondsUntilFog();
                    default -> WhiteHour.secondsLeft();
                };
                server.sendOverlayMessage(Component.translatable("whitehour.clock." + phase, remaining / 60, remaining % 60));
            } else {
                server.sendOverlayMessage(Component.translatable("whitehour.ward.outside"));
            }
        }
        return InteractionResult.SUCCESS;
    }
}
