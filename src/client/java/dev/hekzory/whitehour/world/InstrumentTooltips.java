package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.knowledge.Discovery;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.crafting.display.SlotDisplay;

public final class InstrumentTooltips {
    private InstrumentTooltips() {}

    public static void init() {
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (stack.getItem() instanceof Discovery.RecordItem record) {
                lines.add(hint("drawing." + record.discovery().nameKey()));
                lines.add(known(record.discovery())
                        ? Component.translatable("whitehour.tooltip.known").withStyle(ChatFormatting.GREEN)
                        : hint("read", Component.keybind("key.use")));
            } else if (stack.getItem() instanceof BlockItem item && item.getBlock() instanceof Discovery.Inscription) {
                lines.add(hint("inscription", Component.keybind("key.use")));
                lines.add(hint("copy"));
            } else if (stack.getItem() instanceof WardLanternItem) {
                lines.add(hint("ward"));
                lines.add(hint("charge"));
                var level = Minecraft.getInstance().level;
                if (level != null) {
                    lines.add(WardLantern.supportHint(level, false).copy().withStyle(ChatFormatting.GRAY));
                    lines.add(WardLantern.supportHint(level, true).copy().withStyle(ChatFormatting.GRAY));
                }
                lines.add(hint("signal", Component.keybind("key.sneak"), Component.keybind("key.use")));
            } else if (stack.getItem() instanceof GaugePostItem) {
                lines.add(hint("boundary"));
                lines.add(hint("post"));
                lines.add(hint("survey", Component.keybind("key.use")));
            } else if (stack.getItem() instanceof MistClock) {
                lines.add(hint("dial"));
                lines.add(hint("dial.clear"));
                lines.add(hint("dial.warning"));
                lines.add(hint("dial.whiteout"));
                lines.add(hint("dial.retreat"));
                lines.add(hint("clock", Component.keybind("key.use")));
            }
        });
    }

    // The client book exposes displays, not server recipe keys. Each instrument has one output.
    private static boolean known(Discovery find) {
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        var output = find.recipe().identifier();
        for (var group : player.getRecipeBook().getCollections()) {
            for (var recipe : group.getRecipes()) {
                if (recipe.display().result() instanceof SlotDisplay.ItemStackSlotDisplay result
                        && result.stack().item().is(output)) return true;
            }
        }
        return false;
    }

    private static Component hint(String name, Object... keys) {
        return Component.translatable("whitehour.tooltip." + name, keys)
                .withStyle(keys.length == 0 ? ChatFormatting.GRAY : ChatFormatting.AQUA);
    }
}
