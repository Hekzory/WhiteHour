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
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Private to one listener. No observations of other players or of the sound engine are required. */
public final class Illusions {
    private record Cue(int due, Vec3 point, SoundEvent sound, float gain, float pitch) {}

    private static final RandomSource RANDOM = RandomSource.create();
    private static final List<Cue> pending = new ArrayList<>();
    private static final List<SoundInstance> playing = new ArrayList<>();
    private static Apparition figure;
    private static Vec3 previous;
    private static int time;
    private static int nextEvent;
    private static int walking;
    private static int quietUntil;

    private Illusions() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Illusions::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            Apparition visible = figure;
            if (visible != null && ClientFog.silhouettes() && ClientFog.exposure() > 0) {
                visible.submit(context, time);
            }
        });
    }

    /** Cancel delayed footsteps as well as sounds already playing, without muting any other source. */
    public static void clear() {
        pending.clear();
        if (!playing.isEmpty()) {
            playing.forEach(Minecraft.getInstance().getSoundManager()::stop);
            playing.clear();
        }
        figure = null;
        previous = null;
        time = walking = nextEvent = quietUntil = 0;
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
        if (previous != null && player.position().distanceToSqr(previous) > 16 * 16) clear();
        if (previous == null) {
            previous = player.position();
            nextEvent = 100;
        }

        time++;
        boolean moving = player.onGround() && !player.isPassenger()
                && player.position().subtract(previous).horizontalDistanceSqr() > 0.0025;
        boolean stopped = !moving && walking >= 12 && player.onGround();
        walking = moving ? walking + 1 : 0;
        previous = player.position();

        if (figure != null && (time - figure.began() >= figure.lifetime() || !ClientFog.silhouettes())) {
            figure = null;
        }
        playDue(client);
        if (time < quietUntil || time < nextEvent) return;
        float confusion = ClientFog.disorientation();
        if (confusion < 0.20f) return;

        // After a long stretch of walking, leave time for the player to stop before using a generic cue.
        if (stopped && ClientFog.sounds()) {
            trigger("footsteps");
        } else if (time - nextEvent >= 120) {
            trigger(choose(confusion));
        }
    }

    private static String choose(float confusion) {
        if (confusion >= 0.60f && ClientFog.silhouettes() && (!ClientFog.sounds() || RANDOM.nextInt(3) == 0)) {
            return RANDOM.nextBoolean() ? "silhouette" : "crossing";
        }
        if (confusion >= 0.80f && RANDOM.nextInt(3) == 0) return "presence";
        if (confusion < 0.40f) return "rustle";
        return switch (RANDOM.nextInt(6)) {
            case 0 -> "parallel";
            case 1 -> "bell";
            case 2 -> "rustle";
            case 3 -> "silence";
            default -> "creak";
        };
    }

    /** Manual test cues obey the same safety and accessibility rules as natural events. */
    public static void trigger(String id) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (!exposed(player) || client.level == null) return;
        previous = player.position();
        int interval = ClientFog.intervalSeconds() * 20;
        nextEvent = time + RANDOM.nextIntBetweenInclusive(interval * 2 / 3, interval * 4 / 3);
        if (id.equals("silence")) {
            clear();
            previous = player.position();
            quietUntil = interval * 2;
            return;
        }
        if (id.equals("silhouette") || id.equals("crossing")) {
            if (ClientFog.silhouettes()) {
                figure = Apparition.find(client.level, player, RANDOM, id.equals("crossing"), time);
            }
            return;
        }
        if (!ClientFog.sounds() || ClientFog.volume() <= 0) return;

        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 side = forward.cross(Vec3.Y_AXIS).scale(RANDOM.nextBoolean() ? 1 : -1);
        Vec3 nearby = previous.add(side.scale(5)).add(forward.scale(RANDOM.nextInt(9) - 4));
        pending.clear();
        switch (id) {
            case "footsteps" -> steps(previous.subtract(forward.scale(2)), forward.reverse(), 3);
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
    }
}
