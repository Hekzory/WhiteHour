package dev.hekzory.whitehour.world;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

public final class InstrumentTooltips {
    private InstrumentTooltips() {}

    public static void init() {
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (stack.getItem() instanceof WardLanternItem) {
                lines.add(hint("charge"));
                lines.add(hint("base"));
                lines.add(hint("mount"));
                lines.add(hint("signal", Component.keybind("key.sneak"), Component.keybind("key.use")));
            } else if (stack.getItem() instanceof GaugePostItem) {
                lines.add(hint("boundary"));
                lines.add(hint("survey", Component.keybind("key.use")));
            } else if (stack.getItem() instanceof MistClock) {
                lines.add(hint("clock", Component.keybind("key.use")));
            }
        });
    }

    private static Component hint(String name, Object... keys) {
        return Component.translatable("whitehour.tooltip." + name, keys).withStyle(ChatFormatting.GRAY);
    }
}
