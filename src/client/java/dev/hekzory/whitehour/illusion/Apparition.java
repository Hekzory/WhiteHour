package dev.hekzory.whitehour.illusion;

import com.mojang.math.Axis;
import dev.hekzory.whitehour.client.ClientFog;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A single short-lived model submission. No entities, player profiles, names or hitboxes. */
record Apparition(Vec3 start, Vec3 travel, float rotation, int began, int lifetime) {
    private static final Identifier TEXTURE = Identifier.withDefaultNamespace("textures/block/white_concrete.png");
    private static final HumanoidModel<HumanoidRenderState> MODEL = new HumanoidModel<>(LayerDefinition.create(
            HumanoidModel.createMesh(CubeDeformation.NONE, 0), 64, 32).bakeRoot());

    static Apparition find(ClientLevel level, LocalPlayer player, RandomSource random, boolean moving, int now) {
        float yaw = player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0, yaw);
        Vec3 side = forward.cross(Vec3.Y_AXIS).scale(random.nextBoolean() ? 1 : -1);
        Vec3 travel = moving ? side.scale(4) : Vec3.ZERO;
        float rotation = moving ? (float) Math.toDegrees(Math.atan2(-travel.x, -travel.z)) : -yaw;
        Vec3 start = findTrail(level, player, random, forward, side, travel, false);
        return start == null ? null : new Apparition(start, travel, rotation, now, moving ? 44 : 36);
    }

    static Vec3 findTrail(ClientLevel level, LocalPlayer player, RandomSource random, Vec3 forward, Vec3 side,
                          Vec3 travel, boolean groundLevel) {
        for (int attempt = 0; attempt < 6; attempt++) {
            double distance = groundLevel ? 6 + random.nextInt(4) : 12 + random.nextInt(5);
            Vec3 point = player.position().add(forward.scale(distance))
                    .add(side.scale((random.nextFloat() - 0.5) * (groundLevel ? 2 : 6)));
            // Do not suggest a way across empty air, a river or a solid wall.
            for (int dy = 2; dy >= -3; dy--) {
                Vec3 middle = new Vec3(point.x, Math.floor(point.y) + dy, point.z);
                Vec3 start = middle.subtract(travel.scale(0.5));
                if (!pathClear(level, start, travel, groundLevel)) continue;
                var sight = new ClipContext(player.getEyePosition(), middle.add(0, groundLevel ? 0.25 : 1.4, 0),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
                if (level.clip(sight).getType() == HitResult.Type.MISS) {
                    return start;
                }
            }
        }
        return null;
    }

    private static boolean pathClear(ClientLevel level, Vec3 start, Vec3 travel, boolean groundLevel) {
        // Check the exact footfalls as well as the ground between them, even on a diagonal.
        int steps = groundLevel ? 4 * (Illusions.Passerby.COUNT - 1) : (int) Math.ceil(travel.length() * 4);
        for (int i = 0; i <= steps; i++) {
            Vec3 feet = start.add(travel.scale((double) i / Math.max(1, steps)));
            BlockPos pos = BlockPos.containing(feet);
            BlockPos ground = pos.below();
            if (pos.getY() >= ClientFog.ceiling() || ClientFog.nearLight(feet)
                    || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return false;
            var support = level.getBlockState(ground);
            if ((!support.isFaceSturdy(level, ground, Direction.UP) && !support.is(Blocks.DIRT_PATH))
                    || !support.getFluidState().isEmpty()
                    || !level.getFluidState(pos).isEmpty()
                    || !level.noCollision(AABB.ofSize(feet.add(0, 1, 0), 0.72, 1.99, 0.72))) {
                return false;
            }
        }
        return true;
    }

    void submit(LevelSubmitContext context, int now) {
        float age = now - began + context.levelState().worldPartialTicks;
        float progress = age / lifetime;
        if (progress <= 0 || progress >= 1) return;
        Vec3 pos = start.add(travel.scale(progress)).subtract(context.levelState().cameraRenderState.pos);
        float distanceFade = Math.clamp(((float) pos.length() - 5) / 4, 0f, 1f);
        int alpha = Math.round(220 * distanceFade * Math.min(1, 5 * Math.min(progress, 1 - progress)));
        if (alpha < 4) return;

        HumanoidRenderState state = new HumanoidRenderState();
        state.ageInTicks = age;
        state.xRot = 8;
        state.walkAnimationSpeed = travel.lengthSqr() > 0 ? 0.53f : 0;
        state.walkAnimationPos = age * 0.36f;
        var pose = context.poseStack();
        pose.pushPose();
        pose.translate(pos.x, pos.y, pos.z);
        pose.rotateDegrees(Axis.YP, rotation);
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501f, 0);
        context.submitNodeCollector().submitModel(MODEL, state, pose, RenderTypes.entityTranslucentCull(TEXTURE),
                LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, alpha << 24 | 0x24303a, null, 0);
        pose.popPose();
    }
}
