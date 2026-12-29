package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.FogSnapshot;
import dev.hekzory.whitehour.IllusionCue;
import dev.hekzory.whitehour.acoustics.MistAcoustics;
import dev.hekzory.whitehour.illusion.Illusions;
import dev.hekzory.whitehour.illusion.XaeroMaps;
import dev.hekzory.whitehour.journal.JournalOpen;
import dev.hekzory.whitehour.journal.JournalScreen;
import dev.hekzory.whitehour.render.FieldInstruments;
import dev.hekzory.whitehour.render.FogRenderer;
import dev.hekzory.whitehour.render.mixin.ClientLevelAccessor;
import dev.hekzory.whitehour.world.InstrumentTooltips;
import dev.hekzory.whitehour.world.WardBoundary;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ParticleStatus;

public final class WhiteHourClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientFog.init();
        ReadingHud.init();
        ClientPlayNetworking.registerGlobalReceiver(JournalOpen.TYPE, (data, context) ->
                context.client().gui.setScreen(new JournalScreen(data)));
        ClientPlayNetworking.registerGlobalReceiver(FogSnapshot.TYPE, (data, context) -> {
            ReadingHud.changed(ClientFog.current(), data);
            ClientFog.receive(data);
        });
        ClientPlayNetworking.registerGlobalReceiver(IllusionCue.TYPE, (data, context) -> Illusions.trigger(data.name()));
        ClientPlayNetworking.registerGlobalReceiver(WardBoundary.TYPE, (boundary, context) -> {
            var client = context.client();
            var level = client.level;
            if (level == null || !level.dimension().identifier().equals(boundary.dimension())
                    || !context.player().isWithinBlockInteractionRange(boundary.lamp(), 1)) return;
            // Use vanilla particle settings, but allow the far side of a 32-block ward.
            var dust = new DustParticleOptions(0xffcd6e, 1.4f);
            boundary.forEachVisible(point -> {
                if (((ClientLevelAccessor) level).whitehour$particleLevel(false) != ParticleStatus.MINIMAL) {
                    client.particleEngine.createParticle(dust, point.x, point.y, point.z, 0, 0, 0);
                }
            });
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            WardAmbience.clear(client);
            ClientFog.clear();
            ReadingHud.clear();
            Illusions.clear();
        });
        ClientTickEvents.END_CLIENT_TICK.register(ClientFog::tick);
        ClientTickEvents.END_CLIENT_TICK.register(WardAmbience::tick);
        MistAcoustics.init();
        FieldInstruments.init();
        InstrumentTooltips.init();
        FogRenderer.init();
        XaeroMaps.init();
        Illusions.init();
        ClientDiagnostics.init();
    }
}
