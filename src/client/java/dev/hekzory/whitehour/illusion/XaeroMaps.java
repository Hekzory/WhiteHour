package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.client.ClientFog;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

/** Only affect map presentation. The user's map data, bindings and preferences stay intact. */
public final class XaeroMaps {
    private static boolean radarObserved;

    private XaeroMaps() {}

    public static boolean radarObserved() { return radarObserved; }

    public static void observeRadar() { radarObserved = true; }

    public static void init() {
        var loader = FabricLoader.getInstance();
        if (!loader.isModLoaded("xaeroworldmap") && !loader.isModLoaded("xaerominimap")) return;

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> radarObserved = false);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            String type = screen.getClass().getName();
            if (!type.equals("xaero.map.gui.GuiMap") && !type.equals("xaero.common.gui.GuiWaypoints")) return;

            // Cover the very first frame, even when the map was already open as the fog arrived.
            ScreenEvents.afterExtract(screen).register((current, graphics) -> {
                if (!ClientFog.obscureMaps()) return;
                graphics.nextStratum();
                graphics.fillGradient(0, 0, graphics.guiWidth(), graphics.guiHeight(), 0xff303949, 0xff5d707b);
            });
            ScreenEvents.afterTick(screen).register(current -> {
                if (client.gui.screen() != current || !ClientFog.obscureMaps()) return;
                client.gui.setScreen(null);
                client.gui.hud.setOverlayMessage(Component.translatable("whitehour.map.obscured"), false);
            });
        });
    }
}
