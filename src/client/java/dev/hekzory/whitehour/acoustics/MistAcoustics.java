package dev.hekzory.whitehour.acoustics;

import dev.hekzory.whitehour.MistPattern;
import dev.hekzory.whitehour.client.ClientFog;
import java.util.Objects;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.EXTEfx;

/** Publish listener and path data to the audio thread. No off-thread world reads. */
public final class MistAcoustics {
    private record Listener(Vec3 position, MistPattern pattern, float strength, BlockPos opening, RoomSources room) {}

    private static final boolean SOUND_PHYSICS = FabricLoader.getInstance().isModLoaded("sound_physics_remastered");
    private static volatile Listener listener;

    private MistAcoustics() {}

    public static void init() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> listener = null);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> listener = null);
        // Minecraft notifies listeners before handing a new source to the audio executor.
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> client.getSoundManager().addListener((sound, event, range, loaded) -> {
            Listener ear = listener;
            if (loaded && ear != null && ear.room != null && client.isSameThread() && client.level != null) {
                ear.room.start(client.level, ear.position, sound);
            }
        }));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            float strength = ClientFog.strength();
            var player = client.player;
            if (strength <= 0 || !ClientFog.sounds() || ClientFog.volume() <= 0 || client.level == null || player == null
                    || !player.isAlive() || player.isSpectator() || player.getY() >= ClientFog.ceiling()) {
                listener = null;
                return;
            }
            float t = (float) Math.clamp((ClientFog.ceiling() - player.getY())
                    / (ClientFog.ceiling() - ClientFog.denseBelow()), 0, 1);
            Vec3 position = client.getSoundManager().getListenerTransform().position();
            BlockPos opening = RoomSources.opening(client.level, position);
            RoomSources room = null;
            if (ClientFog.roomAcoustics() && !player.isUnderWater() && (ClientFog.sheltered() || opening != null)) {
                Listener previous = listener;
                if (previous == null || previous.room == null) room = new RoomSources();
                else {
                    room = previous.room;
                    if (!client.isPaused() && (player.tickCount % 4 == 0 || !Objects.equals(previous.opening, opening))) {
                        room.refresh(client, position);
                    }
                }
            }
            listener = new Listener(position, ClientFog.pattern(), strength * t * t * (3 - 2 * t), opening, room);
        });
    }

    public static BlockPos opening() {
        Listener ear = listener;
        return ear == null || ear.room == null ? null : ear.opening;
    }

    public static float damping(MistSound sound, Vec3 point) {
        Listener ear = listener;
        if (ear == null) return 0;
        float outside = sound.damping(ear.strength, ear.pattern, ear.position.distanceTo(point));
        return ear.room == null ? outside : ear.room.damping(sound, point, ear.strength, outside, ear.opening != null);
    }

    /** EFX copies the parameters on assignment. No filter handles live across device changes. */
    public static void lowPass(int source, float damping) {
        if (SOUND_PHYSICS || !AL.getCapabilities().ALC_EXT_EFX) return;
        if (damping == 0) {
            AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
            return;
        }
        int filter = EXTEfx.alGenFilters();
        if (filter == 0) return;
        try {
            EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, MistSound.highFrequencies(damping));
            AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filter);
        } finally {
            EXTEfx.alDeleteFilters(filter);
        }
    }
}
