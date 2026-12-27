package dev.hekzory.capture.mixin;

import dev.hekzory.capture.CaptureEffects;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class FixedSplash implements CaptureEffects.Splash {
    @Shadow protected abstract void doWaterSplashEffect();

    @Override public void captureSplash() {
        doWaterSplashEffect();
    }

    @Redirect(method = "doWaterSplashEffect", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/Entity;random:Lnet/minecraft/util/RandomSource;"))
    private RandomSource splashSeed(Entity entity) {
        return CaptureEffects.random == null ? entity.getRandom() : CaptureEffects.random;
    }
}

@Pseudo
@Mixin(targets = "dev.hekzory.whitehour.render.HearthParticles", remap = false)
abstract class FixedHearth {
    @Redirect(method = {"tick", "find"}, at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/ThreadLocalRandom;nextInt(I)I"))
    private static int source(ThreadLocalRandom random, int bound) {
        return CaptureEffects.random == null ? random.nextInt(bound) : CaptureEffects.random.nextInt(bound);
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/ThreadLocalRandom;nextDouble(DD)D"))
    private static double offset(ThreadLocalRandom random, double min, double max) {
        return CaptureEffects.random == null ? random.nextDouble(min, max)
                : min + CaptureEffects.random.nextDouble() * (max - min);
    }
}

// The provider chooses sprites, the particle itself chooses size, lifetime and motion.
@Mixin(Particle.class)
abstract class FixedParticle {
    @Redirect(method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;DDD)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/RandomSource;create()Lnet/minecraft/util/RandomSource;"))
    private RandomSource particleSeed() {
        return CaptureEffects.random == null ? RandomSource.create() : RandomSource.create(CaptureEffects.random.nextLong());
    }
}

@Mixin(ParticleEngine.class)
abstract class FixedEmissions {
    @Redirect(method = "makeParticle", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/particle/ParticleEngine;random:Lnet/minecraft/util/RandomSource;"))
    private RandomSource providerSeed(ParticleEngine engine) {
        return CaptureEffects.random == null ? engine.getRandom() : CaptureEffects.random;
    }

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void collect(Particle particle, CallbackInfo info) {
        if (CaptureEffects.collect(particle)) info.cancel();
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void extractFixed(ParticlesRenderState state, Frustum frustum, Camera camera, float tick, CallbackInfo info) {
        CaptureEffects.extract(state, frustum, camera);
    }
}

@Mixin(QuadParticleGroup.class)
abstract class FixedQuads {
    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/SingleQuadParticle;extract(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;Lnet/minecraft/client/Camera;F)V"))
    private void skipDuplicates(SingleQuadParticle particle, QuadParticleRenderState state, Camera camera, float tick) {
        if (!CaptureEffects.replace((QuadParticleGroup) (Object) this, particle)) particle.extract(state, camera, tick);
    }
}
