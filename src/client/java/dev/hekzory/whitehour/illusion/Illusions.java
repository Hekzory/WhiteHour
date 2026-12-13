package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.client.ClientFog;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Private to one listener. No observations of other players or of the sound engine are required. */
public final class Illusions {
    private record Cue(int due, Vec3 point, SoundEvent sound, float gain, float pitch) {}

    private static final RandomSource RANDOM = RandomSource.create();
    private static final List<Cue> pending = new ArrayList<>();
    private static final List<SoundInstance> playing = new ArrayList<>();
    private static final FootstepEcho echo = new FootstepEcho();
    private static boolean echoPending;
    private static Apparition figure;
    private static Vec3 previous;
    private static int time;

    private Illusions() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Illusions::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            Apparition visible = figure;
            if (visible != null && ClientFog.exposure() > 0) {
                visible.submit(context, time);
            }
        });
    }

    /** Cancel delayed footsteps as well as sounds already playing, without muting any other source. */
    public static void clear() {
        echo.clear();
        echoPending = false;
        pending.clear();
        if (!playing.isEmpty()) {
            playing.forEach(Minecraft.getInstance().getSoundManager()::stop);
            playing.clear();
        }
        figure = null;
        previous = null;
        time = 0;
    }

    private static boolean exposed(LocalPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator() && ClientFog.exposure() > 0;
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (!exposed(player)) {
            if (previous != null) clear();
            return;
        }
        if (client.isPaused()) return;
        time++;
        if (updateListener(player) && echo.advance(time, player.moveDist)) rememberStep(player);
        if (figure != null && time - figure.began() >= figure.lifetime()) figure = null;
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
        if (echoPending) {
            pending.clear();
            echoPending = false;
        }
        return false;
    }

    private static void rememberStep(LocalPlayer player) {
        var level = player.level();
        // Entity.move still uses this position for sounds, distinct from the vibration source.
        @SuppressWarnings("deprecation") BlockPos support = player.getOnPosLegacy();
        var block = level.getBlockState(support);
        if (block.isAir()) return;
        // Match the player's primary step sound on thin coverings such as snow.
        var cover = level.getBlockState(support.above());
        if (cover.is(BlockTags.INSIDE_STEP_SOUND_BLOCKS) || cover.is(BlockTags.COMBINATION_STEP_SOUND_BLOCKS)) {
            block = cover;
        }
        block.getSounds(level).stepSound().ifPresent(sound -> echo.remember(time, sound.value()));
    }

    /** Check local geometry at playback time in case the listener has moved since dispatch. */
    public static void trigger(String id) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (!exposed(player) || client.level == null) return;
        updateListener(player);
        if (id.equals("silence")) {
            clear();
            return;
        }
        if (id.equals("silhouette") || id.equals("crossing")) {
            figure = Apparition.find(client.level, player, RANDOM, id.equals("crossing"), time);
            return;
        }
        if (!ClientFog.sounds() || ClientFog.volume() <= 0) return;

        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 side = forward.cross(Vec3.Y_AXIS).scale(RANDOM.nextBoolean() ? 1 : -1);
        Vec3 nearby = previous.add(side.scale(5)).add(forward.scale(RANDOM.nextInt(9) - 4));
        pending.clear();
        echoPending = id.equals("footsteps");
        switch (id) {
            case "footsteps" -> echoSteps(previous.subtract(forward.scale(2)), forward.reverse());
            case "parallel" -> steps(nearby.subtract(forward.scale(3)), forward, 5);
            case "creak" -> cue(0, nearby.add(0, 1, 0), SoundEvents.WOODEN_DOOR_OPEN, 0.35f, 0.72f);
            // The vanilla bell sample has a built-in 12x gain.
            case "bell" -> cue(0, previous.add(side.scale(9)).add(0, 3, 0), SoundEvents.BELL_BLOCK, 0.033f, 0.76f);
            case "rustle" -> cue(0, nearby, SoundEvents.PALE_HANGING_MOSS_IDLE, 0.56f, 0.9f);
            case "presence" -> {
                steps(nearby, forward, 3);
                cue(34, nearby.add(forward.scale(3)), SoundEvents.WOODEN_TRAPDOOR_OPEN, 0.36f, 0.84f);
                cue(55, nearby.add(forward.scale(4)), SoundEvents.WOODEN_DOOR_CLOSE, 0.24f, 0.79f);
            }
        }
        playDue(client);
    }

    private static void echoSteps(Vec3 origin, Vec3 direction) {
        if (echo.idle(time)) {
            steps(origin, direction, 3);
            return;
        }
        var sequence = echo.take();
        for (int i = 0; i < sequence.size(); i++) {
            var step = sequence.get(i);
            int delay = 5 + step.tick() - sequence.getFirst().tick();
            cue(delay, origin.add(direction.scale(i * 0.86)), step.sound(), 0.44f - i * 0.05f, 0.95f);
        }
    }

    private static void steps(Vec3 origin, Vec3 direction, int count) {
        var level = Minecraft.getInstance().level;
        for (int i = 0; i < count; i++) {
            Vec3 step = origin.add(direction.scale(i * 0.86));
            var block = level.getBlockState(BlockPos.containing(step.add(0, -0.1, 0)));
            SoundEvent sound = block.getSounds(level).stepSound().or(SoundEvents.GRAVEL::stepSound)
                    .map(Holder::value).orElse(SoundEvents.CREAKING_STEP);
            cue(5 + i * 7, step, sound, 0.44f - i * 0.05f, 0.87f + RANDOM.nextFloat() * 0.16f);
        }
    }

    private static void cue(int delay, Vec3 point, SoundEvent sound, float gain, float pitch) {
        pending.add(new Cue(time + delay, point, sound, gain, pitch));
    }

    private static void playDue(Minecraft client) {
        if (pending.isEmpty() && playing.isEmpty()) return;
        var manager = client.getSoundManager();
        if (!ClientFog.sounds() || ClientFog.volume() <= 0) {
            pending.clear();
            playing.forEach(manager::stop);
            playing.clear();
            return;
        }
        playing.removeIf(sound -> !manager.isActive(sound));
        pending.removeIf(cue -> {
            if (cue.due > time) return false;
            Vec3 pos = cue.point;
            if (ClientFog.nearLight(pos) || pos.y >= ClientFog.ceiling()) return true;
            var sound = new SimpleSoundInstance(cue.sound, SoundSource.AMBIENT,
                    cue.gain * ClientFog.volume(), cue.pitch, SoundInstance.createUnseededRandom(), pos.x, pos.y, pos.z);
            manager.play(sound);
            playing.add(sound);
            return true;
        });
        if (pending.isEmpty()) echoPending = false;
    }
}
