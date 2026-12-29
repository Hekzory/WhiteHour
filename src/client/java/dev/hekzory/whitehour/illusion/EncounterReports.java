package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.journal.Encounters.Seen;
import dev.hekzory.whitehour.journal.Observation;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.EnumSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Keep locations and the sounds themselves on the client. */
final class EncounterReports {
    private static final Identifier WARNING = Identifier.fromNamespaceAndPath(WhiteHour.ID, "warning_bell");
    private static final Identifier CLEAR = Identifier.fromNamespaceAndPath(WhiteHour.ID, "clear_bell");
    private static final EnumSet<Observation> reported = EnumSet.noneOf(Observation.class);
    private static SoundInstance bell;

    private EncounterReports() {}

    static void init() {
        // Real village bells use Blocks volume even when the player muted mist sounds.
        // The listener runs before the engine has decided whether to start the sound.
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> client.getSoundManager().addListener((sound, event, range, loaded) -> {
            if (loaded && sound.getSource() == SoundSource.BLOCKS && client.isSameThread()
                    && (WARNING.equals(sound.getIdentifier()) || CLEAR.equals(sound.getIdentifier()))) bell = sound;
        }));
    }

    static void clear() {
        reported.clear();
        bell = null;
    }

    static void checkBell(Minecraft client) {
        if (bell == null) return;
        if (client.player != null && client.player.isAlive() && !client.player.isSpectator()
                && client.getSoundManager().isActive(bell) && audible(client, bell)) {
            report(WARNING.equals(bell.getIdentifier()) ? Observation.BELL : Observation.RETREAT);
        }
        bell = null;
    }

    static boolean audible(Minecraft client, SoundInstance sound) {
        if (client.options.getFinalSoundSourceVolume(sound.getSource()) <= 0 || sound.getVolume() <= 0) return false;
        float range = sound.getSound().getAttenuationDistance(sound.getVolume());
        return client.getSoundManager().getListenerTransform().position()
                .distanceToSqr(sound.getX(), sound.getY(), sound.getZ()) < range * range;
    }

    static boolean missing(Observation observation) { return !reported.contains(observation); }

    static void report(Observation observation) {
        if (missing(observation) && ClientPlayNetworking.canSend(Seen.TYPE)) {
            ClientPlayNetworking.send(new Seen(observation));
            reported.add(observation);
            if (observation == Observation.PAIR) reported.add(Observation.FIGURE);
        }
    }

    private static boolean inFrame(CameraRenderState camera, Vec3 point) {
        return point != null && camera.initialized && !camera.isPanoramicMode && camera.cullFrustum != null
                && camera.cullFrustum.pointInFrustum(point.x, point.y, point.z);
    }

    static void figures(CameraRenderState camera, Vec3 first, Vec3 second) {
        if (!missing(Observation.FIGURE) && (first == null || second == null || !missing(Observation.PAIR))) return;
        boolean one = inFrame(camera, first);
        boolean two = inFrame(camera, second);
        if (!one && !two) return;
        if ((!one || !two) && !missing(Observation.FIGURE)) return;
        var client = Minecraft.getInstance();
        var eye = camera.pos;
        client.execute(() -> {
            if (!watching(client)) return;
            boolean left = one && WardSystem.reaches(client.level, first, eye);
            boolean right = two && WardSystem.reaches(client.level, second, eye);
            if (left && right) report(Observation.PAIR);
            else if (left || right) report(Observation.FIGURE);
        });
    }

    static void mist(CameraRenderState camera, Vec3 point, Vec3 origin, Observation observation) {
        if (!inFrame(camera, point)) return;
        var client = Minecraft.getInstance();
        var eye = camera.pos;
        client.execute(() -> {
            if (watching(client) && !ClientFog.nearLight(origin) && WardSystem.reaches(client.level, point, eye)) {
                report(observation);
            }
        });
    }

    private static boolean watching(Minecraft client) {
        return client.level != null && client.gui.screen() == null && client.gui.overlay() == null && ClientFog.exposure() > 0;
    }
}
