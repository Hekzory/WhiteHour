package dev.hekzory.whitehour.acoustics;

import dev.hekzory.whitehour.MistPattern;
import dev.hekzory.whitehour.client.ClientFog;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.EXTEfx;

/** Publish one immutable listener snapshot to the audio thread. No off-thread world reads. */
public final class MistAcoustics {
    private record Listener(Vec3 position, MistPattern pattern, float strength) {}

    private static final boolean SOUND_PHYSICS = FabricLoader.getInstance().isModLoaded("sound_physics_remastered");
    private static volatile Listener listener;

    private MistAcoustics() {}

    public static void init() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> listener = null);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            float strength = ClientFog.strength();
            var player = client.player;
            if (strength <= 0 || !ClientFog.sounds() || ClientFog.volume() <= 0 || player == null
                    || !player.isAlive() || player.isSpectator() || player.getY() >= ClientFog.ceiling()) {
                listener = null;
                return;
            }
            float t = (float) Math.clamp((ClientFog.ceiling() - player.getY())
                    / (ClientFog.ceiling() - ClientFog.denseBelow()), 0, 1);
            listener = new Listener(client.getSoundManager().getListenerTransform().position(),
                    ClientFog.pattern(), strength * t * t * (3 - 2 * t));
        });
    }

    public static float damping(MistSound sound, Vec3 point) {
        Listener ear = listener;
        return ear == null ? 0 : sound.damping(ear.strength, ear.pattern, ear.position.distanceTo(point));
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
