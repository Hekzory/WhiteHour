package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.FogSnapshot;
import dev.hekzory.whitehour.IllusionCue;
import dev.hekzory.whitehour.acoustics.MistAcoustics;
import dev.hekzory.whitehour.illusion.Illusions;
import dev.hekzory.whitehour.illusion.XaeroMaps;
import dev.hekzory.whitehour.render.FieldInstruments;
import dev.hekzory.whitehour.render.FogRenderer;
import dev.hekzory.whitehour.world.InstrumentTooltips;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class WhiteHourClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientFog.init();
        ReadingHud.init();
        ClientPlayNetworking.registerGlobalReceiver(FogSnapshot.TYPE, (data, context) -> {
            ReadingHud.changed(ClientFog.current(), data);
            ClientFog.receive(data);
        });
        ClientPlayNetworking.registerGlobalReceiver(IllusionCue.TYPE, (data, context) -> Illusions.trigger(data.name()));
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
