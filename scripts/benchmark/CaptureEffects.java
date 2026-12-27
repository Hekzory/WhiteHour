package dev.hekzory.capture;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.BubbleParticle;
import net.minecraft.client.particle.FlameParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SmokeParticle;
import net.minecraft.client.particle.SplashParticle;
import net.minecraft.client.particle.WhiteAshParticle;
import net.minecraft.client.particle.WhiteSmokeParticle;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Replay one emission through the normal providers, independent of client tick rate. */
public final class CaptureEffects {
    public interface Splash {
        void captureSplash();
    }

    private static final BlockPos FURNACE = new BlockPos(0, 70, -6);
    private static QuadParticleGroup group;
    private static boolean water;
    private static boolean rendered;
    // Non-null only while invoking the emitters and advancing their particles.
    public static RandomSource random;

    private CaptureEffects() {}

    static boolean ready(Minecraft game, String name, boolean boat) throws ReflectiveOperationException {
        if (group != null) return rendered;
        var furnace = boat ? null : game.level.getBlockState(FURNACE);
        if (!boat && (!furnace.is(Blocks.FURNACE) || !furnace.getValue(BlockStateProperties.LIT))) return false;
        group = new QuadParticleGroup(game.particleEngine, ParticleRenderType.SINGLE_QUADS);
        water = boat;
        random = RandomSource.create(681);
        try {
            if (boat) {
                ((Splash) game.player.getVehicle()).captureSplash();
            } else {
                furnace.getBlock().animateTick(furnace, game.level, FURNACE, random);
                // Keep vanilla fire identical between stops, sample different
                // steam and dust sources on the way past the windows.
                random = RandomSource.create(name.hashCode());
                hearth(game);
            }
            for (int i = 0; i < 3; i++) group.tickParticles();
            if (group.isEmpty()) throw new IllegalStateException("Missing particles at " + name);
        } finally {
            random = null;
        }
        // Motion runs after render. Wait until the next extraction actually
        // included the particles, even on a slow software Vulkan device.
        return false;
    }

    private static void hearth(Minecraft game) throws ReflectiveOperationException {
        Class<?> hearth;
        try {
            hearth = Class.forName("dev.hekzory.whitehour.render.HearthParticles");
        } catch (ClassNotFoundException legacy) {
            return;
        }
        var delay = hearth.getDeclaredField("delay");
        delay.setAccessible(true);
        var tick = hearth.getDeclaredMethod("tick", Minecraft.class);
        tick.setAccessible(true);
        int previous = delay.getInt(null);
        try {
            delay.setInt(null, 1);
            tick.invoke(null, game);
        } finally {
            delay.setInt(null, previous);
        }
    }

    public static boolean collect(Particle particle) {
        if (Motion.atCarving()) return true;
        if (random == null) return false;
        group.add(particle);
        return true;
    }

    public static boolean replace(QuadParticleGroup source, Particle particle) {
        if (group == null || source == group) return false;
        return water ? particle instanceof SplashParticle || particle instanceof BubbleParticle
                : particle instanceof FlameParticle || particle instanceof SmokeParticle
                || particle instanceof WhiteSmokeParticle || particle instanceof WhiteAshParticle;
    }

    public static void extract(ParticlesRenderState state, Frustum frustum, Camera camera) {
        if (group == null) return;
        var quads = (QuadParticleRenderState) group.extractRenderState(frustum, camera, 0);
        if (quads.isEmpty()) throw new IllegalStateException("No staged particles in the camera frustum");
        state.add(quads);
        rendered = true;
    }

    static void release() {
        group = null;
        rendered = false;
    }
}
