package dev.hekzory.whitehour;

import dev.hekzory.whitehour.illusion.IllusionSite;
import dev.hekzory.whitehour.journal.Encounters;
import dev.hekzory.whitehour.journal.Journal;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import static dev.hekzory.whitehour.WhiteHour.*;

final class Exposure {
    private static final Map<UUID, FogSnapshot> SENT = new HashMap<>();
    private static final Map<UUID, Vec3> SURVEY_EYES = new HashMap<>();
    private static final Map<UUID, IllusionSchedule> SCHEDULES = new HashMap<>();
    private static final RandomGenerator RANDOM = RandomGenerator.getDefault();

    static void clear() {
        Encounters.clear();
        SENT.clear();
        SURVEY_EYES.clear();
        resetSchedules();
    }

    static void resetSchedules() { SCHEDULES.clear(); }

    static void forget(ServerPlayer player) {
        Encounters.forget(player);
        SENT.remove(player.getUUID());
        SURVEY_EYES.remove(player.getUUID());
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

    private static FogSnapshot sample(ServerPlayer player, int elapsed, boolean inspect) {
        UUID id = player.getUUID();
        var previous = SENT.get(id);
        var dimension = player.level().dimension().identifier();
        boolean changedLevel = previous == null || !dimension.equals(previous.dimension());
        boolean enabled = enabled(player.level()) && !player.isSpectator();
        float strength = enabled ? weather.strength() : 0;
        boolean alive = player.isAlive();
        if (changedLevel || !alive || player.isSpectator()) Encounters.forget(player);
        boolean low = alive && strength > 0 && player.getY() < ceiling();
        boolean shelter = low && WardSystem.sheltered(player, inspect || changedLevel);
        boolean ward = low && WardSystem.warded(player);
        float density = low && !shelter && !ward ? weather.density(player.getY()) : 0;
        float danger = weather.phase == Phase.WHITEOUT ? density * strength : 0;
        NameVisibility.update(player, danger);
        int recovery = ward ? config.lanternRecoverySeconds
                : shelter ? config.shelterRecoverySeconds : config.highlandRecoverySeconds;
        var state = weather.players.getOrDefault(id, Weather.Traveller.NEW);
        if (alive && elapsed > 0 && (danger > 0 || state.confusion() > 0)) {
            state = state.update(config, activeTicks(), danger, recovery, elapsed);
            weather.players.put(id, state);
            weather.setDirty();
        }
        // Remember even an empty survey so a stationary gauge only scans once per second.
        Vec3 eye = enabled && strength == 0 && WardSystem.surveying(player) ? player.getEyePosition() : null;
        boolean moved = eye != null && !eye.equals(SURVEY_EYES.put(id, eye));
        if (eye == null) SURVEY_EYES.remove(id);
        boolean refreshLights = inspect || changedLevel || moved || activeTicks() % 20 == 0
                || previous.phase() != weather.phase || (previous.strength() > 0) != (strength > 0)
                || (previous.exposure() > 0) != (danger > 0);
        var lights = strength == 0 && eye == null ? List.<BlockPos>of()
                : refreshLights ? WardSystem.lanterns(player) : previous.lanterns();
        // In clear weather only the gauge needs protection, on the same cadence as its contour.
        boolean warded = eye == null ? ward : refreshLights ? WardSystem.warded(player) : previous.warded();
        var value = new FogSnapshot(dimension, ceiling(), denseBelow(), config.visibilityBlocks, strength, danger,
                (float) state.confusion(), shelter, warded, config.obscureXaeroMaps && danger > 0,
                config.lanternRadius, lights, low && !ward ? WardSystem.opening(player) : null,
                // The deadline stays constant between ordinary snapshots, including during clear weather.
                enabled ? player.level().getGameTime() + weather.remaining : 0, enabled ? weather.duration : 0,
                enabled ? weather.transitionStart : 0, enabled ? weather.phase : Phase.CLEAR, enabled ? weather.progress() : 0,
                weather.pattern, weather.windSeed);
        if (!value.equals(previous) || (elapsed > 0 && activeTicks() % 100 == 0)) {
            if (!ServerPlayNetworking.canSend(player, FogSnapshot.TYPE)) return null;
            ServerPlayNetworking.send(player, value);
            if (elapsed > 0) Journal.height(player, previous, value);
            SENT.put(id, value);
        }
        if (changedLevel || weather.phase != Phase.WHITEOUT || !alive) SCHEDULES.remove(id);
        return value;
    }

    static void refreshFrozen(ServerPlayer player) {
        // Bypass time-based caches without ticking or resetting an encounter.
        sample(player, 0, true);
    }

    static void update(ServerPlayer player, int elapsed) {
        var value = sample(player, elapsed, false);
        if (value == null) return;
        UUID id = player.getUUID();
        if (value.exposure() == 0) {
            var schedule = SCHEDULES.get(id);
            if (schedule != null) schedule.shelter();
            return;
        }
        if (elapsed > 0) {
            var schedule = SCHEDULES.computeIfAbsent(id, key -> new IllusionSchedule());
            String cue = schedule.tick(config, weather.pattern, RANDOM, activeTicks(), elapsed, player.position(),
                    player.onGround() && !player.isPassenger(), value.disorientation(),
                    landmarks -> IllusionSite.survey(player, landmarks, ceiling()));
            if (cue != null && ServerPlayNetworking.canSend(player, IllusionCue.TYPE)) {
                // Preserve the original figure's repeat history even when the light takes its slot.
                if (IllusionCue.visual(cue) && weather.drawLight(id, RANDOM)) {
                    cue = "wisp";
                    schedule.reserveLight(activeTicks());
                }
                Encounters.send(player, cue);
            }
        }
    }

    private static Component failure(String reason, String fallback) {
        return Component.translatableWithFallback("whitehour.event." + reason, fallback);
    }

    /** Send fresh conditions before a test cue, without advancing time or postponing cues on failure. */
    static Component request(ServerPlayer player, String cue) {
        if (!player.isAlive()) return failure("dead", "The player must respawn first.");
        if (player.isSpectator()) return failure("spectator", "Spectators cannot receive illusions.");
        if (!enabled(player.level())) return failure("dimension", "Mist is disabled in this dimension.");
        if (weather.phase != Phase.WHITEOUT) return failure("phase", "Illusions require the whiteout phase.");
        if (player.getY() >= ceiling()) return failure("high", "The player is above the mist.");
        if (!config.silhouettes && IllusionCue.visual(cue)) return failure("disabled", "Visual illusions are disabled on the server.");
        if (!ServerPlayNetworking.canSend(player, IllusionCue.TYPE))
            return failure("client", "The client cannot receive illusions.");
        var value = sample(player, 0, true);
        if (value == null) return failure("client", "The client cannot receive illusions.");
        if (value.sheltered()) return failure("shelter", "The player is sheltered.");
        if (value.exposure() == 0) return failure("ward", "A ward lantern protects the player.");
        var schedule = SCHEDULES.computeIfAbsent(player.getUUID(), key -> new IllusionSchedule());
        schedule.defer(config, weather.pattern, RANDOM, activeTicks(), cue);
        Encounters.send(player, cue);
        return null;
    }
}
