package dev.hekzory.whitehour.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.illusion.Illusions;
import dev.hekzory.whitehour.illusion.XaeroMaps;
import dev.hekzory.whitehour.render.FogRenderer;
import dev.hekzory.whitehour.render.SodiumSupport;
import dev.hekzory.whitehour.render.TerrainSections;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/** Requested locally, with no server permissions or packets. */
final class ClientDiagnostics {
    private static final List<String> OPTIONAL = List.of("iris", "jade", "lambdynlights", "xaerominimap",
            "xaeroworldmap", "ambientsounds", "presencefootsteps", "sound_physics_remastered",
            "modmenu", "yet_another_config_lib_v3");

    private ClientDiagnostics() {}

    static void init() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                literal("whclient")
                        .then(literal("integrations").executes(ctx -> integrations(ctx.getSource())))
                        .then(literal("stats").executes(ctx -> stats(ctx.getSource())))));
    }

    private static Component yesNo(boolean value) {
        return Component.translatable(value ? "gui.yes" : "gui.no");
    }

    private static int integrations(FabricClientCommandSource source) {
        var loader = FabricLoader.getInstance();
        var version = loader.getModContainer(WhiteHour.ID).orElseThrow().getMetadata().getVersion();
        var renderer = FogRenderer.diagnostics();
        source.sendFeedback(Component.translatable("whitehour.diagnostics.renderer", version.getFriendlyString(),
                RenderSystem.getDevice().getDeviceInfo().backendName(),
                Component.translatable("whitehour.settings.quality." + ClientFog.quality())));
        source.sendFeedback(Component.translatable("whitehour.diagnostics.lights", renderer.wards(), renderer.lights()));
        var terrain = TerrainSections.diagnostics();
        var option = TerrainSections.SODIUM ? Component.literal("Sodium " + SodiumSupport.VERSION + " · Use Fog Occlusion")
                : Component.translatable("whitehour.settings.title").append(" · ")
                        .append(Component.translatable("whitehour.settings.fogOcclusion"));
        source.sendFeedback(Component.translatable("whitehour.diagnostics.terrain", option,
                Component.translatable("whitehour.terrain." + terrain.status().name().toLowerCase(Locale.ROOT)),
                terrain.considered(), terrain.skipped()));
        var detected = new StringJoiner(", ").setEmptyValue("—");
        for (String id : OPTIONAL) {
            loader.getModContainer(id).ifPresent(mod -> detected.add(mod.getMetadata().getName()));
        }
        source.sendFeedback(Component.translatable("whitehour.diagnostics.mods", detected.toString()));
        if (loader.isModLoaded("iris")) {
            source.sendFeedback(Component.translatable("whitehour.diagnostics.shaders", yesNo(renderer.shaderPack())));
        }
        if (loader.isModLoaded("xaerominimap")) {
            source.sendFeedback(Component.translatable("whitehour.diagnostics.radar", yesNo(XaeroMaps.radarObserved())));
        }
        if (loader.isModLoaded("xaerominimap") || loader.isModLoaded("xaeroworldmap")) {
            source.sendFeedback(Component.translatable("whitehour.diagnostics.maps", yesNo(ClientFog.obscureMaps())));
        }
        return 1;
    }

    private static int stats(FabricClientCommandSource source) {
        var stats = Illusions.stats();
        source.sendFeedback(Component.translatable("whitehour.diagnostics.illusions",
                stats.received(), stats.played(), stats.pending()));
        if (stats.played() >= 2) {
            source.sendFeedback(Component.translatable("whitehour.diagnostics.interval",
                    String.format(Locale.ROOT, "%.1f", stats.meanSeconds())));
        }
        source.sendFeedback(Component.translatable("whitehour.diagnostics.skipped",
                stats.terrain(), stats.protectedArea(), stats.surroundings()));
        source.sendFeedback(Component.translatable("whitehour.diagnostics.other",
                stats.noMemory(), stats.muted(), stats.interrupted(), stats.silence()));
        return 1;
    }
}
