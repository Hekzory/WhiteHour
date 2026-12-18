package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.world.WardSystem;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** One local draft at the nearest exposed edge, even where several wards overlap. */
final class WardAmbience {
    private static final SoundEvent DRAFT = SoundEvent.createVariableRangeEvent(
            Identifier.fromNamespaceAndPath("whitehour", "ward_draft"));
    private static ClientLevel world;
    private static Draft wind;
    private static SoundInstance wick;
    private static int nextWick;
    private static int retry;

    private WardAmbience() {}

    static void clear(Minecraft client) {
        silence(client);
        world = null;
        nextWick = retry = 0;
    }

    private static void silence(Minecraft client) {
        if (wind != null) client.getSoundManager().stop(wind);
        if (wick != null) client.getSoundManager().stop(wick);
        wind = null;
        wick = null;
    }

    static void tick(Minecraft client) {
        var level = client.level;
        if (level != world) clear(client);
        world = level;
        var player = client.player;
        float gain = ClientFog.strength() * ClientFog.volume();
        if (level == null || player == null || !player.isAlive() || player.isSpectator()
                || !ClientFog.sounds() || gain <= 0 || player.getY() >= ClientFog.ceiling()) {
            silence(client);
            return;
        }
        if (client.isPaused()) return;
        if (nextWick > 0) nextWick--;
        if (retry > 0) retry--;

        int radius = ClientFog.lanternRadius();
        Vec3 body = player.getBoundingBox().getCenter();
        Vec3 eye = player.getEyePosition();
        Vec3 lamp = null;
        double nearest = (radius + 4) * (radius + 4);
        for (var pos : ClientFog.lanterns()) {
            double distance = pos.distToCenterSqr(body);
            if (distance >= nearest || !WardSystem.reaches(level, pos, eye)) continue;
            nearest = distance;
            lamp = Vec3.atCenterOf(pos);
        }
        double edge = Math.sqrt(nearest) - radius;
        // Deep inside any overlapping field there is no audible boundary.
        if (lamp == null || edge < -4) {
            silence(client);
            return;
        }

        var sounds = client.getSoundManager();
        if (edge > 0) {
            if (wick != null) sounds.stop(wick);
            wick = null;
            if (wind != null && !sounds.isActive(wind)) wind = null;
            if (wind == null && retry > 0) return;
            boolean start = wind == null;
            if (start) wind = new Draft();
            Vec3 rim = lamp.lerp(body, radius / Math.sqrt(nearest));
            float envelope = (float) Math.min(1, Math.min(edge * 1.5, (4 - edge) * 0.6));
            wind.update(rim, gain * 0.18f * envelope);
            if (start) {
                sounds.play(wind);
                retry = 20;
            }
        } else {
            if (wind != null) sounds.stop(wind);
            wind = null;
            if (wick != null && !sounds.isActive(wick)) wick = null;
            if (wick != null || nextWick > 0) return;
            var random = ThreadLocalRandom.current();
            // Vanilla candle samples attenuate to silence at three blocks.
            // Keep the direction to the wick even at the edge of a large ward.
            Vec3 point = eye.lerp(lamp, 1.0 / Math.max(1.0, eye.distanceTo(lamp)));
            wick = new SimpleSoundInstance(SoundEvents.CANDLE_AMBIENT, SoundSource.AMBIENT,
                    gain * 1.4f, random.nextFloat(0.9f, 1.1f), SoundInstance.createUnseededRandom(),
                    point.x, point.y, point.z);
            sounds.play(wick);
            nextWick = random.nextInt(90, 181);
        }
    }

    private static final class Draft extends AbstractTickableSoundInstance {
        private float target;

        Draft() {
            super(DRAFT, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            looping = true;
            pitch = 0.65f;
            volume = 0;
        }

        void update(Vec3 point, float gain) {
            x = point.x;
            y = point.y;
            z = point.z;
            target = gain;
            if (volume == 0) volume = target * 0.25f;
        }

        @Override
        public void tick() {
            volume += (target - volume) * 0.35f;
        }
    }
}
