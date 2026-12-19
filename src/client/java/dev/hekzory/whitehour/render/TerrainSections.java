package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.phys.Vec3;

/** Only accessed on the render thread, from level submission to the mist pass. */
public final class TerrainSections {
    public static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
    public static final TransparentSightlines BACKDROP = new TransparentSightlines();
    private static MistHorizon.View view;
    private static int considered, skipped;

    private TerrainSections() {}

    static void begin(MistHorizon horizon, Vec3 eye, Atmosphere air) {
        if (horizon.amount() < 1 || ShaderPacks.active() || !SODIUM && !ClientFog.fogOcclusion()) return;
        double rim = 0;
        for (var lamp : air.wards()) {
            rim = Math.max(rim, eye.distanceTo(Vec3.atCenterOf(lamp)) + 1.25 * air.radius() + 1);
        }
        view = horizon.view(eye, rim);
    }

    static void reset() {
        BACKDROP.clear();
        view = null;
        considered = skipped = 0;
    }

    public static MistHorizon.View current() { return view; }

    public static void count(int total, int hidden) {
        considered += total;
        skipped += hidden;
    }

    public static int considered() { return considered; }
    public static int skipped() { return skipped; }

    /** Optional Sodium adapter. Keep sodium classes out of the vanilla class path. */
    public interface Region {
        void whitehour$protect(MistHorizon.View view);
        void whitehour$prepare(MistHorizon.View view);
    }
}
