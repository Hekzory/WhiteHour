package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** One short-lived particle at a time, regardless of the number of windows or furnaces. */
final class HearthParticles {
    private static int delay = 40;

    private HearthParticles() {}

    static void reset() {
        delay = 40;
    }

    static void tick(Minecraft minecraft) {
        if (minecraft.isPaused()) return;
        var level = minecraft.level;
        var player = minecraft.player;
        var setting = minecraft.options.particles().get();
        if (level == null || player == null || !player.isAlive() || player.isSpectator() || player.isUnderWater()
                || setting == ParticleStatus.MINIMAL || !ClientFog.sheltered() || ClientFog.opening() != null
                || ClientFog.strength() < 0.15f) {
            reset();
            return;
        }
        if (--delay > 0) return;
        var random = ThreadLocalRandom.current();
        delay = random.nextInt(45, 91) * (setting == ParticleStatus.DECREASED ? 2 : 1);
        boolean steam = random.nextInt(3) == 0;
        Vec3 eye = player.getEyePosition();
        BlockPos source = find(level, BlockPos.containing(eye), steam, random);
        if (source == null) return;

        Vec3 center = Vec3.atCenterOf(source);
        Vec3 point = steam ? center.add(random.nextDouble(-0.15, 0.15), 0.56, random.nextDouble(-0.15, 0.15))
                : center.add(eye.subtract(center).normalize().scale(random.nextDouble(0.85, 1.25)))
                        .add(random.nextDouble(-0.2, 0.2), random.nextDouble(-0.3, 0.3), random.nextDouble(-0.2, 0.2));
        if (point.distanceToSqr(minecraft.gameRenderer.mainCamera().position()) < 4
                || !level.getBlockState(BlockPos.containing(point)).isAir()
                || level.clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                        .getType() != HitResult.Type.MISS) return;

        var particle = minecraft.particleEngine.createParticle(steam ? ParticleTypes.WHITE_SMOKE : ParticleTypes.WHITE_ASH,
                point.x, point.y, point.z, 0, 0, 0);
        if (particle == null) return;
        particle.scale(steam ? 0.42f : 0.18f);
        particle.setLifetime(steam ? 12 : 26);
        particle.setParticleSpeed(random.nextDouble(-0.004, 0.004), steam ? 0.013 : 0.003,
                random.nextDouble(-0.004, 0.004));
        if (!steam && particle instanceof SingleQuadParticle quad) quad.setColor(0.96f, 0.91f, 0.79f);
    }

    private static BlockPos find(ClientLevel level, BlockPos at, boolean steam, ThreadLocalRandom random) {
        BlockPos choice = null;
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-4, -2, -4), at.offset(4, 2, 4))) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) continue;
            var state = chunk.getBlockState(pos);
            if (state.isAir()) continue;
            if (steam) {
                if (!(state.is(Blocks.FURNACE) || state.is(Blocks.SMOKER) || state.is(Blocks.BLAST_FURNACE)) || !state.getValue(BlockStateProperties.LIT)
                        || !chunk.getBlockState(pos.above()).isAir()) continue;
            } else if (!lit(level, state, pos)) continue;
            if (random.nextInt(++count) == 0) choice = pos.immutable();
        }
        return choice;
    }

    private static boolean lit(ClientLevel level, BlockState state, BlockPos pos) {
        var block = state.getBlock();
        if (state.getLightEmission() > 0 && (block instanceof LanternBlock || ClientFog.lanterns().contains(pos))) return true;
        return LocalLights.glass(state) && level.getMaxLocalRawBrightness(pos) >= 9;
    }
}
