package dev.hekzory.whitehour;

import dev.hekzory.whitehour.world.WardSystem;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

public final class WhiteHour implements ModInitializer {
    public static final String ID = "whitehour";
    static ServerConfig config = new ServerConfig();
    static Weather weather;

    @Override
    public void onInitialize() {
        WardSystem.init();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> reload());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            weather = server.getDataStorage().computeIfAbsent(Weather.TYPE);
            weather.setDirty();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            WardSystem.clear();
            weather = null;
        });
        ServerTickEvents.END_SERVER_TICK.register(WhiteHour::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> HourCommands.register(dispatcher));
    }

    static void reload() {
        ServerConfig next = ConfigFile.read("server.json", new ServerConfig());
        next.validate();
        config = next;
    }

    private static void tick(MinecraftServer server) {
        if (weather == null) return;
        if (weather.tick(config, !server.getPlayerList().getPlayers().isEmpty())) announce(server);
        WardSystem.tick(server);
    }

    static void announce(MinecraftServer server) {
        if (weather.phase == Phase.WARNING) WardSystem.warn(server);
        for (var player : server.getPlayerList().getPlayers()) {
            if (enabled(player.level())) player.sendOverlayMessage(Component.translatable("whitehour.phase." + phase()));
        }
    }

    public static ServerConfig config() { return config; }
    public static boolean enabled(Level level) { return config.dimensions.contains(level.dimension().identifier().toString()); }
    public static long activeTicks() { return weather == null ? 0 : weather.activeTicks; }
    public static long clearTicks() { return weather == null ? 0 : weather.clearTicks; }
    public static boolean clearWeather() { return weather != null && weather.phase == Phase.CLEAR; }
    public static int ceiling() { return weather == null ? config.ceiling : weather.ceiling; }
    public static int denseBelow() { return weather == null ? config.denseBelow : weather.denseBelow; }
    public static String phase() { return weather.phase.id(); }
    public static int secondsLeft() { return (weather.remaining + 19) / 20; }
    public static int secondsUntilFog() {
        return switch (weather.phase) {
            case CLEAR -> secondsLeft() + config.warningSeconds;
            case WARNING -> secondsLeft();
            case WHITEOUT -> 0;
            case RETREAT -> secondsLeft() + config.clearSeconds + config.warningSeconds;
        };
    }
}
