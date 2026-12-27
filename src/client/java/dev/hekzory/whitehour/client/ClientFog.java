package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.ConfigFile;
import dev.hekzory.whitehour.FogSnapshot;
import dev.hekzory.whitehour.MistPattern;
import dev.hekzory.whitehour.Phase;
import dev.hekzory.whitehour.render.WaveMotion;
import dev.hekzory.whitehour.world.WardSystem;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

public final class ClientFog {
    static final class Preferences {
        int quality = 1;
        boolean fogOcclusion = true;
        // Before alpha.22 only the warning could be shown separately.
        private Boolean allPhaseMessages;
        Map<String, Boolean> hints = new LinkedHashMap<>();
        boolean sounds = true;
        boolean clockTicking = true;
        boolean roomAcoustics = true;
        float volume = 0.6f;

        boolean show(Hint hint) {
            Boolean value = hints == null ? null : hints.get(hint.key);
            return value != null ? value : hint.defaultValue(Boolean.TRUE.equals(allPhaseMessages));
        }

        Preferences copy() {
            var copy = new Preferences();
            copy.quality = Math.clamp(quality, 0, 2);
            copy.fogOcclusion = fogOcclusion;
            if (hints != null) copy.hints.putAll(hints);
            for (var hint : Hint.values()) copy.hints.put(hint.key, show(hint));
            copy.sounds = sounds;
            copy.clockTicking = clockTicking;
            copy.roomAcoustics = roomAcoustics;
            if (Float.isFinite(volume)) copy.volume = Math.clamp(volume, 0, 1);
            return copy;
        }
    }

    private static volatile Preferences prefs = new Preferences();
    private static volatile FogSnapshot last;
    private static volatile WaveMotion shown = WaveMotion.CLEAR;

    private ClientFog() {}

    static void init() {
        var result = ConfigFile.readClient(new Preferences().copy());
        prefs = result.settings().copy();
        if (result.backup() == null && !result.unavailable()) return;
        String path = "config/whitehour/" + (result.backup() == null ? "client.json" : result.backup().getFileName());
        String key = result.backup() == null ? "unavailable" : "backup";
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> SystemToast.add(client.gui.toastManager(),
                new SystemToast.SystemToastId(), Component.translatable("whitehour.settings.defaults"),
                Component.translatable("whitehour.settings." + key, path)));
    }

    static Preferences edit() { return prefs.copy(); }

    static void save(Preferences draft) throws IOException {
        // The screen can stay open after saving. Keep subsequent edits separate from live settings.
        Preferences next = draft.copy();
        ConfigFile.write("client.json", next);
        if (!prefs.hints.equals(next.hints)) ReadingHud.clear();
        prefs = next;
    }

    static void receive(FogSnapshot value) {
        if (last == null || !last.dimension().equals(value.dimension())) {
            shown = WaveMotion.start(value.phase(), value.strength(), value.progress());
        }
        last = value;
    }

    static void clear() {
        last = null;
        shown = WaveMotion.CLEAR;
    }

    static void tick(Minecraft client) {
        if (client.isPaused()) return;
        FogSnapshot fog = current();
        shown = fog == null ? WaveMotion.CLEAR : shown.tick(fog.phase(), fog.strength(), fog.progress());
    }

    public static FogSnapshot current() {
        var level = Minecraft.getInstance().level;
        FogSnapshot fog = last;
        return level != null && fog != null && level.dimension().identifier().equals(fog.dimension()) ? fog : null;
    }

    /** Avoid placing illusions inside a visible ward, even for an observer outside it. */
    public static boolean nearLight(Vec3 point) {
        var level = Minecraft.getInstance().level;
        if (level == null) return false;
        int radius = lanternRadius();
        for (BlockPos pos : lanterns()) {
            if (point.distanceToSqr(Vec3.atCenterOf(pos)) <= radius * radius && WardSystem.reaches(level, pos, point)) return true;
        }
        return false;
    }

    private static float progress(Phase phase, float inactive) {
        var state = current();
        return state != null && state.phase() == phase ? state.progress() : inactive;
    }

    public static float warningProgress() { return progress(Phase.WARNING, -1); }
    public static float retreatProgress() { return progress(Phase.RETREAT, -1); }
    public static float afterglow() { return progress(Phase.CLEAR, 0); }
    public static boolean obscureMaps() { return current() != null && last.obscureMaps() && exposure() > 0; }
    public static WaveMotion motion() { return current() == null ? WaveMotion.CLEAR : shown; }
    public static float strength() { return motion().strength(); }
    public static float exposure() {
        FogSnapshot fog = current();
        var player = Minecraft.getInstance().player;
        return fog != null && player != null && player.isAlive() && !player.isSpectator()
                && player.getY() < fog.ceiling() ? fog.exposure() : 0;
    }
    public static float disorientation() { return current() == null ? 0 : last.disorientation(); }
    public static BlockPos opening() { return current() == null ? null : last.opening(); }
    public static boolean sheltered() { return current() != null && last.sheltered(); }
    public static int ceiling() { return last == null ? 96 : last.ceiling(); }
    public static int denseBelow() { return last == null ? 72 : last.denseBelow(); }
    public static int visibilityBlocks() { return last == null ? 50 : last.visibilityBlocks(); }
    public static MistPattern pattern() { return last == null ? MistPattern.NORMAL : last.pattern(); }
    public static int windSeed() { return last == null ? 0 : last.windSeed(); }
    public static int lanternRadius() { return last == null ? 12 : last.lanternRadius(); }
    public static List<BlockPos> lanterns() { return current() == null ? List.of() : last.lanterns(); }
    public static int quality() { return prefs.quality; }
    public static boolean fogOcclusion() { return prefs.fogOcclusion; }
    public static boolean show(Hint hint) { return prefs.show(hint); }
    public static boolean sounds() { return prefs.sounds; }
    public static boolean clockTicking() { return prefs.clockTicking; }
    public static boolean roomAcoustics() { return prefs.roomAcoustics; }
    public static float volume() { return prefs.volume; }
}
