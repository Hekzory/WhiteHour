package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.knowledge.Discovery;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.level.Level;

public final class InstrumentTooltips {
    private InstrumentTooltips() {}

    /** A short row of examples from the current world's support tags, in data pack order. */
    public static List<ItemStack> supports(Level level, boolean hanging) {
        var examples = new ArrayList<ItemStack>();
        var blocks = level.registryAccess().lookupOrThrow(Registries.BLOCK);
        for (var support : blocks.getTagOrEmpty(hanging ? WardLantern.MOUNTS : WardLantern.BASES)) {
            var item = support.value().asItem();
            if (item != Items.AIR) examples.add(item.getDefaultInstance());
            if (examples.size() == 5) break;
        }
        return examples;
    }

    public static void init() {
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (stack.getItem() instanceof Discovery.RecordItem record) {
                lines.add(hint("drawing." + record.discovery().nameKey()));
                if (known(record.discovery())) {
                    lines.add(Component.translatable("whitehour.tooltip.known").withStyle(ChatFormatting.GREEN));
                } else {
                    lines.add(hint("read", Component.keybind("key.use")));
                    if (record.isDrawing()) lines.add(hint("single_use"));
                }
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
