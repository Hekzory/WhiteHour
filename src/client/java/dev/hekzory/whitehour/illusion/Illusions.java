package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.IllusionCue;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.IllusionStats.Attempt;
import dev.hekzory.whitehour.illusion.IllusionStats.Outcome;
import dev.hekzory.whitehour.journal.Observation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Private to one listener. The server controls timing and the local scene controls placement. */
public final class Illusions {
    private record Cue(int due, Vec3 point, SoundEvent sound, float gain, float pitch) {}

    private static final RandomSource RANDOM = RandomSource.create();
    private static final double STRIDE = 0.86;
    private static final int FIRST_STEP = 5;
    private static final int STEP_INTERVAL = 7;
    private static final List<Cue> pending = new ArrayList<>();
    private static final List<SoundInstance> playing = new ArrayList<>();
    private static final FootstepEcho echo = new FootstepEcho();
    private static IllusionStats stats = new IllusionStats();
    private static Attempt audio;
    private static Attempt turn;
    private static Attempt passage;
    private static boolean echoPending;
    private static Apparition figure;
    private static Apparition second;
    private static int turnDeadline;
    private static float facing;
    private static Passerby passerby;
    private static WanderingLight wisp;
    private static Glow glow;
    private static Vec3 previous;
    private static int time;

    private Illusions() {}

    public static IllusionStats.Snapshot stats() { return stats.snapshot(); }

    /** The same four footfalls drive both the surface sounds and the curls in the fog. */
    public record Passerby(Vec3 start, Vec3 stride, int firstTick) {
        static final int COUNT = 4;
        static final int FADE = 23;

        public float age(float partialTick) {
            return (time - firstTick + partialTick) / STEP_INTERVAL;
        }

        public float interval() { return (float) STEP_INTERVAL / FADE; }

        boolean finished() { return time - firstTick >= (COUNT - 1) * STEP_INTERVAL + FADE; }
    }

    /** The fog pass asks for the stride only after its camera and depth checks. */
    public static Passerby passerby() {
        if (ClientFog.exposure() <= 0) return null;
        if (passerby != null && time > passerby.firstTick()) passage.finish(Outcome.PLAYED);
        return passerby;
    }

    public record Glow(Vec3 point, Vec3 previous, float gain, double surface) {}

    /** Losing sight or the last free light slot ends the event instead of flashing it back on. */
    public static Glow light(ClientLevel level, Vec3 eye, boolean available) {
        if (wisp == null) return null;
        glow = available && ClientFog.exposure() > 0 ? wisp.sample(level, eye, time) : null;
        if (glow == null) cancelLight(Outcome.INTERRUPTED);
        return glow;
    }

    private static void cancelLight(Outcome reason) {
        if (wisp != null) wisp.attempt().reject(reason);
        wisp = null;
        glow = null;
    }

    /** Called once after composition. A queued sound or a reserved light slot is not a sighting. */
    public static void composited(CameraRenderState camera, float partial) {
        if (glow == null && passerby == null) return;
        if (glow != null && glow.gain() >= 0.1f && EncounterReports.missing(Observation.WISP)) {
            var point = glow.previous().lerp(glow.point(), partial);
            EncounterReports.mist(camera, point, point, Observation.WISP);
        }
        if (passerby == null || !EncounterReports.missing(Observation.PASSERBY)) return;
        // Follow the active curls in valley.fsh:footfalls, including their rise and distance fade.
        for (int i = 0; i < Passerby.COUNT; i++) {
            float age = (passerby.age(partial) - i) * passerby.interval();
            if (age < 0.05f || age > 0.9f) continue;
            Vec3 foot = passerby.start().add(passerby.stride().scale(i));
            Vec3 point = foot.add(0, 0.09 + 0.59 * age, 0);
            double distance = point.distanceToSqr(camera.pos);
            if (distance >= 1 && distance < 17 * 17) {
                EncounterReports.mist(camera, point, foot, Observation.PASSERBY);
                if (!EncounterReports.missing(Observation.PASSERBY)) return;
            }
        }
    }

    public static void init() {
        ActionRecorder.init();
        EncounterReports.init();
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> stats = new IllusionStats());
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> clear());
        ClientTickEvents.END_CLIENT_TICK.register(Illusions::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            Apparition visible = figure;
            if (visible != null && ClientFog.exposure() > 0) {
                var first = visible.submit(context, time);
                var partner = second == null ? null : second.submit(context, time);
                EncounterReports.figures(context.levelState().cameraRenderState, first, partner);
            }
        });
    }

    /** Cancel delayed footsteps as well as sounds already playing, without muting any other source. */
    public static void clear() {
        ActionRecorder.clear();
        EncounterReports.clear();
        stopPlayback(Outcome.INTERRUPTED);
    }

    private static void cancelAudio(Outcome reason) {
        if (audio != null) audio.reject(reason);
        audio = null;
        pending.clear();
        echoPending = false;
    }

    private static void cancelFigure(Outcome reason) {
        if (figure != null) figure.attempt().reject(reason);
        figure = second = null;
    }

    private static void cancelPasserby(Outcome reason) {
        if (passage != null) passage.reject(reason);
        passerby = null;
        passage = null;
    }

    private static void cancelTurn(Outcome reason) {
        if (turn != null) turn.finish(reason);
        turn = null;
        turnDeadline = 0;
    }

    private static void stopPlayback(Outcome reason) {
        echo.clear();
        cancelAudio(reason);
        if (!playing.isEmpty()) {
            playing.forEach(Minecraft.getInstance().getSoundManager()::stop);
            playing.clear();
        }
        cancelLight(reason);
        cancelFigure(reason);
        cancelTurn(reason);
        cancelPasserby(reason);
        previous = null;
        time = 0;
    }

    private static boolean exposed(LocalPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator() && ClientFog.exposure() > 0;
    }

    private static void tick(Minecraft client) {
        EncounterReports.checkBell(client);
        LocalPlayer player = client.player;
        if (!client.isPaused()) ActionRecorder.tick(player);
        if (!exposed(player)) {
            if (previous != null) stopPlayback(Outcome.PROTECTED);
            return;
        }
        if (client.isPaused()) return;
        time++;
        stats.tick();
        if (updateListener(player) && echo.advance(time, player.moveDist)) rememberStep(player);
        if (turnDeadline > 0) {
            if (time > turnDeadline) cancelTurn(Outcome.INTERRUPTED);
            else if (Math.abs(Mth.wrapDegrees(player.getYRot() - facing)) >= 95) {
                figure = Apparition.find(client.level, player, RANDOM, "latecomer", time, turn);
                turn = null;
                turnDeadline = 0;
            }
        }
        if (figure != null && time - figure.began() >= figure.lifetime()) cancelFigure(Outcome.INTERRUPTED);
        if (wisp != null && wisp.finished(time)) cancelLight(Outcome.INTERRUPTED);
        if (passerby != null && passerby.finished()) cancelPasserby(Outcome.INTERRUPTED);
        playDue(client);
    }

    private static boolean updateListener(LocalPlayer player) {
        double movedSqr = previous == null ? 0 : player.position().distanceToSqr(previous);
        if (movedSqr > 16 * 16) clear();
        previous = player.position();
        if (movedSqr <= 2 * 2 && player.onGround() && !player.isPassenger() && !player.isDiscrete()
                && !player.getAbilities().flying && !player.isFallFlying() && !player.isSwimming() && !player.isInLiquid()
                && ClientFog.sounds() && ClientFog.volume() > 0) return true;
        echo.clear();
        if (echoPending) cancelAudio(Outcome.INTERRUPTED);
        return false;
    }

    private static void rememberStep(LocalPlayer player) {
        // Entity.move still uses this position for sounds, distinct from the vibration source.
        @SuppressWarnings("deprecation") BlockPos support = player.getOnPosLegacy();
        surfaceSound(player.level(), support).ifPresent(sound -> echo.remember(time, sound.value()));
    }

    static Optional<Holder<SoundEvent>> surfaceSound(Level level, BlockPos support) {
        var block = level.getBlockState(support);
        if (block.isAir()) return Optional.empty();
        // Match the player's primary step sound on thin coverings such as snow.
        var cover = level.getBlockState(support.above());
        if (cover.is(BlockTags.INSIDE_STEP_SOUND_BLOCKS) || cover.is(BlockTags.COMBINATION_STEP_SOUND_BLOCKS)) {
            block = cover;
        }
        return block.getSounds(level).stepSound();
    }

    /** Check local geometry at playback time in case the listener has moved since dispatch. */
    public static void trigger(String id) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        Attempt event = stats.receive();
        if (!exposed(player) || client.level == null) {
            event.finish(Outcome.PROTECTED);
            return;
        }
        boolean onFoot = updateListener(player);
        if (id.equals("silence")) {
            event.finish(Outcome.SILENCE);
            stopPlayback(Outcome.INTERRUPTED);
            return;
        }
        cancelTurn(Outcome.INTERRUPTED);
        cancelLight(Outcome.INTERRUPTED);
        if (id.equals("wisp")) {
            cancelFigure(Outcome.INTERRUPTED);
            cancelPasserby(Outcome.INTERRUPTED);
            wisp = WanderingLight.find(client.level, player, RANDOM, time, event);
            return;
        }
        if (id.equals("latecomer")) {
            // Reserve a short window. Only a genuine look back can reveal this figure.
            cancelFigure(Outcome.INTERRUPTED);
            turn = event;
            facing = player.getYRot();
            turnDeadline = time + 100;
            return;
        }
        if (IllusionCue.isFigure(id)) {
            cancelFigure(Outcome.INTERRUPTED);
            figure = Apparition.find(client.level, player, RANDOM, id, time, event);
            second = figure != null && id.equals("pair") ? figure.partner(client.level, player, RANDOM) : null;
            return;
        }
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        if (id.equals("passerby")) {
            Vec3 side = forward.cross(Vec3.Y_AXIS).scale(RANDOM.nextBoolean() ? 1 : -1);
            Vec3 stride = side.scale(STRIDE);
            var trail = Apparition.findTrail(client.level, player, RANDOM, forward, side,
                    stride.scale(Passerby.COUNT - 1), true, event);
            if (trail == null) {
                event.reject(Outcome.TERRAIN);
                return;
            }
            Vec3 start = trail.at(0);
            cancelPasserby(Outcome.INTERRUPTED);
            passage = event;
            passerby = new Passerby(start, stride, time + FIRST_STEP);
            cancelAudio(Outcome.INTERRUPTED);
            if (ClientFog.sounds() && ClientFog.volume() > 0) steps(start, side, Passerby.COUNT);
            return;
        }
        if (!ClientFog.sounds() || ClientFog.volume() <= 0) {
            event.finish(Outcome.MUTED);
            return;
        }
        if (id.equals("footsteps") && !onFoot) {
            event.finish(Outcome.INTERRUPTED);
            return;
        }
        cancelAudio(Outcome.INTERRUPTED);
        audio = event;
        echoPending = id.equals("footsteps");
        if (echoPending) echoSteps(previous.subtract(forward.scale(2)), forward.reverse());
        else if (id.equals("memory")) ActionRecorder.replay(player, RANDOM, event);
        else LocalSoundscape.play(id, client.level, player, RANDOM, event);
        if (pending.isEmpty()) cancelAudio(Outcome.SURROUNDINGS);
        else playDue(client);
    }

    private static void echoSteps(Vec3 origin, Vec3 direction) {
        var sequence = echo.take();
        // The server can detect a stop after only one or two steps. Keep the
        // original cue for short walks and stationary operator requests.
        if (sequence.isEmpty()) {
            steps(origin, direction, 3);
            return;
        }
        for (int i = 0; i < sequence.size(); i++) {
            var step = sequence.get(i);
            int delay = FIRST_STEP + step.tick() - sequence.getFirst().tick();
            cue(delay, origin.add(direction.scale(i * STRIDE)), step.sound(), 0.44f - i * 0.05f, 0.95f);
        }
    }

    private static void steps(Vec3 origin, Vec3 direction, int count) {
        var level = Minecraft.getInstance().level;
        for (int i = 0; i < count; i++) {
            Vec3 step = origin.add(direction.scale(i * STRIDE));
            SoundEvent sound = surfaceSound(level, BlockPos.containing(step.add(0, -0.1, 0)))
                    .or(SoundEvents.GRAVEL::stepSound)
                    .map(Holder::value).orElse(SoundEvents.CREAKING_STEP);
            cue(FIRST_STEP + i * STEP_INTERVAL, step, sound, 0.44f - i * 0.05f, 0.87f + RANDOM.nextFloat() * 0.16f);
        }
    }

    static void cue(int delay, Vec3 point, SoundEvent sound, float gain, float pitch) {
        pending.add(new Cue(time + delay, point, sound, gain, pitch));
    }

    private static void playDue(Minecraft client) {
        if (pending.isEmpty() && playing.isEmpty()) return;
        var manager = client.getSoundManager();
        if (!ClientFog.sounds() || ClientFog.volume() <= 0) {
            cancelAudio(Outcome.MUTED);
            playing.forEach(manager::stop);
            playing.clear();
            return;
        }
        playing.removeIf(sound -> !manager.isActive(sound));
        pending.removeIf(cue -> {
            if (cue.due > time) return false;
            Vec3 pos = cue.point;
            if (ClientFog.nearLight(pos) || pos.y >= ClientFog.ceiling()) {
                if (audio != null) audio.blocked();
                return true;
            }
            var sound = new SimpleSoundInstance(cue.sound, SoundSource.AMBIENT,
                    cue.gain * ClientFog.volume(), cue.pitch, SoundInstance.createUnseededRandom(), pos.x, pos.y, pos.z);
            var result = manager.play(sound);
            if (result != SoundEngine.PlayResult.NOT_STARTED) playing.add(sound);
            // The passerby's sounds share its visual outcome. Muting the audio
            // queue must still leave the curls a chance to appear.
            Attempt event = audio == null ? passage : audio;
            if (event != null && result == SoundEngine.PlayResult.STARTED) {
                event.finish(Outcome.PLAYED);
                if (echoPending && EncounterReports.audible(client, sound)) EncounterReports.report(Observation.STEPS);
            }
            return true;
        });
        if (pending.isEmpty() && audio != null) cancelAudio(Outcome.INTERRUPTED);
    }
}
