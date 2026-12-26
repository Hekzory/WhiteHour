package dev.hekzory.whitehour.world;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class InstrumentTooltips {
    private InstrumentTooltips() {}

    public static void init() {
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (stack.getItem() instanceof WardLanternItem) {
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

    private static Component hint(String name, Object... keys) {
        return Component.translatable("whitehour.tooltip." + name, keys)
                .withStyle(keys.length == 0 ? ChatFormatting.GRAY : ChatFormatting.AQUA);
    }
}
