package dev.hekzory.whitehour;

import dev.hekzory.whitehour.illusion.IllusionSite;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import static dev.hekzory.whitehour.WhiteHour.*;

final class Exposure {
    private static final Map<UUID, FogSnapshot> SENT = new HashMap<>();
    private static final Map<UUID, IllusionSchedule> SCHEDULES = new HashMap<>();
    private static final RandomGenerator RANDOM = RandomGenerator.getDefault();

    static void clear() {
        SENT.clear();
        resetSchedules();
    }

    static void resetSchedules() { SCHEDULES.clear(); }

    static void forget(ServerPlayer player) {
        SENT.remove(player.getUUID());
        SCHEDULES.remove(player.getUUID());
    }

    static FogSnapshot current(ServerPlayer player) { return SENT.get(player.getUUID()); }

    static void join(ServerPlayer player) {
        if (weather.phase == Phase.WHITEOUT) {
            weather.players.compute(player.getUUID(), (id, previous) ->
                    (previous == null ? Weather.Traveller.NEW : previous).join(activeTicks(), config));
            weather.setDirty();
        }
        update(player, 0);
    }

    static void update(ServerPlayer player, int elapsed) {
        UUID id = player.getUUID();
        var previous = SENT.get(id);
        var dimension = player.level().dimension().identifier();
        boolean changedLevel = previous == null || !dimension.equals(previous.dimension());
        boolean enabled = enabled(player.level()) && !player.isSpectator();
        float strength = enabled ? weather.strength(config) : 0;
        boolean low = strength > 0 && player.getY() < ceiling();
        boolean shelter = low && WardSystem.sheltered(player);
        boolean ward = low && WardSystem.warded(player);
        float density = low && !shelter && !ward ? weather.density(player.getY()) : 0;
        float danger = weather.phase == Phase.WHITEOUT ? density * strength : 0;
        NameVisibility.update(player, danger);
        int recovery = ward ? config.lanternRecoverySeconds
                : shelter ? config.shelterRecoverySeconds : config.highlandRecoverySeconds;
        var state = weather.players.getOrDefault(id, Weather.Traveller.NEW);
        if (elapsed > 0 && (danger > 0 || state.confusion() > 0)) {
            state = state.update(config, activeTicks(), danger, recovery, elapsed);
            weather.players.put(id, state);
            weather.setDirty();
        }
        boolean refreshLights = changedLevel || previous.strength() == 0 || activeTicks() % 20 == 0
                || (previous.exposure() > 0) != (danger > 0);
        // The gauge also works while building in clear weather. Stop sending
        // positions as soon as the player puts it away and there is no mist.
        var lights = strength == 0 && !WardSystem.surveying(player) ? List.<BlockPos>of()
                : refreshLights ? WardSystem.lanterns(player) : previous.lanterns();
        var value = new FogSnapshot(dimension, ceiling(), denseBelow(), config.visibilityBlocks, strength, danger,
                (float) state.confusion(), shelter, config.obscureXaeroMaps && danger > 0,
                config.lanternRadius, lights, low && !ward ? WardSystem.opening(player) : null,
                // The deadline stays constant between ordinary snapshots, including during clear weather.
                enabled ? player.level().getGameTime() + weather.remaining : 0, enabled ? weather.phase.ticks(config) : 0,
                enabled ? weather.phase : Phase.CLEAR, enabled ? weather.progress(config) : 0,
                weather.pattern, weather.windSeed);
        if (!value.equals(previous) || activeTicks() % 100 == 0) {
            if (!ServerPlayNetworking.canSend(player, FogSnapshot.TYPE)) return;
            ServerPlayNetworking.send(player, value);
            SENT.put(id, value);
        }
        if (changedLevel || weather.phase != Phase.WHITEOUT || !player.isAlive()) SCHEDULES.remove(id);
        if (danger == 0) {
            var schedule = SCHEDULES.get(id);
            if (schedule != null) schedule.shelter();
            return;
        }
        if (elapsed > 0 && player.isAlive()) {
            var schedule = SCHEDULES.computeIfAbsent(id, key -> new IllusionSchedule());
            String cue = schedule.tick(config, weather.pattern, RANDOM, activeTicks(), elapsed, player.position(),
                    player.onGround() && !player.isPassenger(), value.disorientation(),
                    landmarks -> IllusionSite.survey(player, landmarks, ceiling()));
            if (cue != null && ServerPlayNetworking.canSend(player, IllusionCue.TYPE)) {
                // Keep the original slot and its cooldown. A failed placement never retries.
                if (IllusionCue.visual(cue) && weather.drawLight(id, RANDOM)) cue = "wisp";
                ServerPlayNetworking.send(player, new IllusionCue(cue));
            }
        }
    }

    static boolean request(ServerPlayer player, String cue) {
        if (!config.silhouettes && IllusionCue.visual(cue)) return false;
        if (!ServerPlayNetworking.canSend(player, IllusionCue.TYPE)) return false;
        var schedule = SCHEDULES.get(player.getUUID());
        if (schedule != null) schedule.defer(config, weather.pattern, RANDOM, activeTicks(), cue);
        ServerPlayNetworking.send(player, new IllusionCue(cue));
        return true;
    }
}
