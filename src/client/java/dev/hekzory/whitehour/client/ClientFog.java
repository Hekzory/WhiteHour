package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.ConfigFile;
import dev.hekzory.whitehour.FogSnapshot;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public final class ClientFog {
    private static final class Preferences {
        int quality = 1;
        boolean sounds = true;
        boolean silhouettes = true;
        float volume = 0.6f;
        int intervalSeconds = 45;
    }

    private static final Preferences prefs = ConfigFile.read("client.json", new Preferences());
    private static volatile FogSnapshot last;
    private static volatile float shown;

    private ClientFog() {}

    static void receive(FogSnapshot value) {
        if (last == null || !last.dimension().equals(value.dimension())) shown = value.strength();
        last = value;
    }

    static void clear() {
        last = null;
        shown = 0;
    }

    static void tick(Minecraft client) {
        if (client.isPaused()) return;
        FogSnapshot fog = current();
        if (fog == null || fog.strength() == 0) shown = 0;
        else shown += (fog.strength() - shown) * 0.3f;
    }

    private static FogSnapshot current() {
        var level = Minecraft.getInstance().level;
        FogSnapshot fog = last;
        return level != null && fog != null && level.dimension().identifier().equals(fog.dimension()) ? fog : null;
    }

    /** Avoid placing illusions inside a visible ward, even for an observer outside it. */
    public static boolean nearLight(Vec3 point) {
        int radius = lanternRadius();
        for (BlockPos pos : lanterns()) {
            if (point.distanceToSqr(Vec3.atCenterOf(pos)) <= radius * radius) return true;
        }
        return false;
    }

    public static boolean obscureMaps() { return current() != null && last.obscureMaps() && exposure() > 0; }
    public static float strength() { return current() == null ? 0 : shown; }
    public static float exposure() {
        FogSnapshot fog = current();
        var player = Minecraft.getInstance().player;
        return fog != null && player != null && player.isAlive() && !player.isSpectator()
                && player.getY() < fog.ceiling() ? fog.exposure() : 0;
    }
    public static float disorientation() { return current() == null ? 0 : last.disorientation(); }
    public static boolean sheltered() { return current() != null && last.sheltered(); }
    public static int ceiling() { return last == null ? 96 : last.ceiling(); }
    public static int denseBelow() { return last == null ? 72 : last.denseBelow(); }
    public static int lanternRadius() { return last == null ? 12 : last.lanternRadius(); }
    public static List<BlockPos> lanterns() { return current() == null ? List.of() : last.lanterns(); }
    public static int quality() { return Math.clamp(prefs.quality, 0, 2); }
    public static boolean sounds() { return prefs.sounds; }
    public static boolean silhouettes() { return prefs.silhouettes; }
    public static float volume() { return Math.clamp(prefs.volume, 0, 1); }
    public static int intervalSeconds() { return Math.clamp(prefs.intervalSeconds, 5, 600); }
}
