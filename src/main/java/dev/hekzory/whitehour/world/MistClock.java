package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;

final class MistClock extends Item {
    MistClock(Properties properties) {
        super(properties.stacksTo(1));
    }

    private static int face(ServerLevel level) {
        if (!WhiteHour.enabled(level)) return 7;
        return switch (WhiteHour.phase()) {
            case "warning" -> 4;
            case "whiteout" -> 5;
            case "retreat" -> 6;
            default -> Math.clamp(4 - Math.ceilDiv(WhiteHour.secondsLeft() * 4, WhiteHour.config().clearSeconds), 0, 3);
        };
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, EquipmentSlot slot) {
        if (WhiteHour.activeTicks() % 20 != 0) return;
        float dial = face(level);
        var current = stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA, CustomModelData.EMPTY);
        if (!current.floats().isEmpty() && current.floats().getFirst() == dial) return;
        List<Float> floats = new ArrayList<>(current.floats());
        if (floats.isEmpty()) floats.add(dial);
        else floats.set(0, dial);
        stack.set(DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(floats, current.flags(), current.strings(), current.colors()));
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
