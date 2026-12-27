package dev.hekzory.whitehour.client;

import com.mojang.logging.LogUtils;
import dev.hekzory.whitehour.render.TerrainSections;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.OptionGroup;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import dev.isxander.yacl3.api.controller.BooleanControllerBuilder;
import dev.isxander.yacl3.api.controller.CyclingListControllerBuilder;
import dev.isxander.yacl3.api.controller.FloatSliderControllerBuilder;
import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ClientSettingsScreen {
    private static final String PREFIX = "whitehour.settings.";
    private static final SystemToast.SystemToastId SAVE_ERROR = new SystemToast.SystemToastId();

    private ClientSettingsScreen() {}

    static Screen create(Screen parent) {
        var defaults = new ClientFog.Preferences();
        var draft = ClientFog.edit();
        var quality = option("quality", defaults.quality, () -> draft.quality, value -> draft.quality = value)
                .controller(option -> CyclingListControllerBuilder.create(option).values(0, 1, 2)
                        .formatValue(value -> Component.translatable(PREFIX + "quality." + value)))
                .build();
        var volume = option("volume", defaults.volume, () -> draft.volume, value -> draft.volume = value)
                .controller(option -> FloatSliderControllerBuilder.create(option).range(0f, 1f).step(0.01f)
                        .formatValue(value -> Component.literal(Math.round(value * 100) + "%")))
                .available(draft.sounds)
                .build();
        var ticking = option("clockTicking", defaults.clockTicking, () -> draft.clockTicking,
                value -> draft.clockTicking = value)
                .controller(option -> BooleanControllerBuilder.create(option).onOffFormatter())
                .available(draft.sounds)
                .build();
        var acoustics = option("roomAcoustics", defaults.roomAcoustics, () -> draft.roomAcoustics,
                value -> draft.roomAcoustics = value)
                .controller(option -> BooleanControllerBuilder.create(option).onOffFormatter())
                .available(draft.sounds)
                .build();
        var sounds = option("sounds", defaults.sounds, () -> draft.sounds, value -> draft.sounds = value)
                .controller(option -> BooleanControllerBuilder.create(option).onOffFormatter())
                .addListener((option, event) -> {
                    volume.setAvailable(option.pendingValue());
                    ticking.setAvailable(option.pendingValue());
                    acoustics.setAvailable(option.pendingValue());
                })
                .build();

        var category = ConfigCategory.createBuilder().name(Component.translatable(PREFIX + "category"))
                .option(quality);
        if (!TerrainSections.SODIUM) {
            category.option(option("fogOcclusion", defaults.fogOcclusion, () -> draft.fogOcclusion,
                    value -> draft.fogOcclusion = value)
                    .controller(option -> BooleanControllerBuilder.create(option).onOffFormatter()).build());
        }
        var hints = ConfigCategory.createBuilder().name(Component.translatable(PREFIX + "hints"))
                .group(group(draft, "phases", Hint.WARNING, Hint.WHITEOUT, Hint.RETREAT, Hint.CLEAR))
                .group(group(draft, "readings", Hint.CLOCK, Hint.GAUGE, Hint.LANTERN, Hint.POST))
                .group(group(draft, "other", Hint.MAP));
        if (FabricLoader.getInstance().isModLoaded("jade")) {
            hints.group(group(draft, "jade", Hint.JADE_LANTERN, Hint.JADE_POST));
        }
        return YetAnotherConfigLib.createBuilder()
                .title(Component.translatable(PREFIX + "title"))
                .category(category.option(sounds).option(volume).option(ticking).option(acoustics).build())
                .category(hints.build())
                .save(() -> {
                    try {
                        ClientFog.save(draft);
                    } catch (IOException e) {
                        LogUtils.getLogger().error("Could not save White Hour client settings", e);
                        var gui = Minecraft.getInstance().gui;
                        gui.setScreen(parent);
                        SystemToast.addOrUpdate(gui.toastManager(), SAVE_ERROR,
                                Component.translatable(PREFIX + "title"), Component.translatable(PREFIX + "error"));
                    }
                })
                .build().generateScreen(parent);
    }

    private static OptionGroup group(ClientFog.Preferences draft, String name, Hint... hints) {
        var group = OptionGroup.createBuilder().name(Component.translatable(PREFIX + "hints." + name));
        for (var hint : hints) {
            group.option(option("hints." + hint.key, hint.defaultValue(false), () -> draft.show(hint),
                    value -> draft.hints.put(hint.key, value))
                    .controller(option -> BooleanControllerBuilder.create(option).onOffFormatter()).build());
        }
        return group.build();
    }

    private static <T> Option.Builder<T> option(String key, T initial, Supplier<T> read, Consumer<T> set) {
        return Option.<T>createBuilder()
                .binding(initial, read, set)
                .name(Component.translatable(PREFIX + key))
                .description(OptionDescription.of(Component.translatable(PREFIX + key + ".description")));
    }
}
