package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import net.minecraft.world.phys.Vec3;

/** Render-thread counters. Only the last completed terrain pass is published to the client. */
public final class TerrainSections {
    public static final boolean SODIUM = !SodiumSupport.VERSION.isEmpty();
    public static final TransparentSightlines BACKDROP = new TransparentSightlines();
    private static MistHorizon.View view;
    private static int considered, skipped;
    public enum Status { WAITING, UNSUPPORTED, DISABLED, SHADERS, CLEAR, CAMERA, SHELTER, THIN, BACKDROP, ACTIVE }
    public record Diagnostics(Status status, int considered, int skipped) {}
    private static final Diagnostics EMPTY = new Diagnostics(Status.WAITING, 0, 0);
    private static volatile Diagnostics last = EMPTY;
    private static Status status, blocked;

    private TerrainSections() {}

    static void begin(MistHorizon horizon, Vec3 eye, Atmosphere air) {
        status = Status.THIN;
        if (horizon.amount() < 1 || blocked != null) return;
        double rim = 0;
        for (var lamp : air.wards()) {
            rim = Math.max(rim, eye.distanceTo(Vec3.atCenterOf(lamp)) + 1.25 * air.radius() + 1);
        }
        view = horizon.view(eye, rim);
        if (view != null) status = Status.WAITING;
    }

    static void reset() {
        if (SODIUM && !SodiumSupport.SUPPORTED) blocked = Status.UNSUPPORTED;
        else if (ShaderPacks.active()) blocked = Status.SHADERS;
        else if (!SODIUM && !ClientFog.fogOcclusion()) blocked = Status.DISABLED;
        else blocked = null;
        status = Status.CLEAR;
        BACKDROP.clear();
        view = null;
        considered = skipped = 0;
    }

    static void skip(Status reason) { status = reason; }

    public static MistHorizon.View sodiumView(boolean enabled) {
        if (enabled) return view;
        status = Status.DISABLED;
        return null;
    }

    static void finish() {
        if (blocked != null) status = blocked;
        var previous = last;
        if (previous.status != status || previous.considered != considered || previous.skipped != skipped) {
            last = new Diagnostics(status, considered, skipped);
        }
    }

    public static Diagnostics diagnostics() { return last; }
    static void disconnect() { last = EMPTY; }

    public static MistHorizon.View current() { return view; }

    public static void count(int total, int hidden) {
        status = BACKDROP.full() ? Status.BACKDROP : Status.ACTIVE;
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
