package dev.hekzory.whitehour;

import dev.hekzory.whitehour.journal.Encounters;
import dev.hekzory.whitehour.journal.Journal;
import dev.hekzory.whitehour.knowledge.Discovery;
import dev.hekzory.whitehour.knowledge.RecipeKnowledge;
import dev.hekzory.whitehour.world.WardSystem;
import dev.hekzory.whitehour.worldgen.DiscoveryStructures;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

public final class WhiteHour implements ModInitializer {
    public static final String ID = "whitehour";
    static ServerConfig config = new ServerConfig();
    static Weather weather;

    @Override
    public void onInitialize() {
        WardSystem.init();
        Discovery.init();
        RecipeKnowledge.init();
        Journal.init();
        Encounters.init();
        DiscoveryStructures.init();
        NameVisibility.init();
        PayloadTypeRegistry.clientboundPlay().register(FogSnapshot.TYPE, FogSnapshot.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(IllusionCue.TYPE, IllusionCue.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GaugePulse.TYPE, GaugePulse.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(InstrumentReading.TYPE, InstrumentReading.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Exposure.join(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Exposure.forget(handler.player));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> reload());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            weather = server.getDataStorage().computeIfAbsent(Weather.TYPE);
            weather.setDirty();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            Exposure.clear();
            WardSystem.clear();
            weather = null;
        });
        ServerTickEvents.END_SERVER_TICK.register(WhiteHour::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> HourCommands.register(dispatcher));
    }

    static void reload() {
        ServerConfig next = ConfigFile.read("server.json", new ServerConfig());
        next.validate();
        if (next.intervalSeconds != config.intervalSeconds) Exposure.resetSchedules();
        var previous = config;
        config = next;
        if (!previous.dimensions.equals(next.dimensions)) WardSystem.dimensionsChanged(previous.dimensions);
    }

    private static void tick(MinecraftServer server) {
        // Fabric still calls this hook while frozen. Vanilla runs game elements on each /tick step.
        if (weather == null) return;
        var players = server.getPlayerList().getPlayers();
        if (!server.tickRateManager().runsNormally()) {
            // Players can still walk into shelter and change blocks while the world is frozen.
            if (server.getTickCount() % 5 == 0) players.forEach(Exposure::refreshFrozen);
            return;
        }
        boolean changed = weather.tick(config, !players.isEmpty());
        WardSystem.tick(server);
        int elapsed = activeTicks() % 5 == 0 ? 5 : 0;
        if (changed) announce(server, elapsed);
        else if (elapsed > 0) {
            for (var player : players) Exposure.update(player, elapsed);
        }
        if (!players.isEmpty() && weather.warnAnimals()) AnimalWarning.warn(players, weather.windSeed);
    }

    static void announce(MinecraftServer server, int elapsed) {
        if (weather.phase == Phase.WARNING || weather.phase == Phase.RETREAT) WardSystem.warn(server);
        for (var player : server.getPlayerList().getPlayers()) {
            Exposure.update(player, elapsed);
        }
    }

    /** Most recent conditions on the server thread. Empty before a player joins. */
    public static java.util.Optional<FogSnapshot> conditions(ServerPlayer player) {
        return java.util.Optional.ofNullable(Exposure.current(player));
    }

    public static ServerConfig config() { return config; }
    public static boolean enabled(Level level) { return config.dimensions.contains(level.dimension().identifier().toString()); }
    public static long activeTicks() { return weather == null ? 0 : weather.activeTicks; }
    public static long clearTicks() { return weather == null ? 0 : weather.clearTicks; }
    public static float mistStrength() { return weather == null ? 0 : weather.strength(); }
    public static boolean clearWeather() { return weather != null && weather.phase == Phase.CLEAR; }
    public static int ceiling() { return weather == null ? config.ceiling : weather.ceiling; }
    public static int denseBelow() { return weather == null ? config.denseBelow : weather.denseBelow; }
    public static String phase() { return weather.phase.id(); }
    public static int secondsLeft() { return (weather.remaining + 19) / 20; }
    public static int clockTicks() {
        return weather.remaining + (weather.phase == Phase.CLEAR ? Phase.WARNING.ticks(config) : 0);
    }
}
