package dev.hekzory.whitehour.illusion;

import com.mojang.math.Axis;
import dev.hekzory.whitehour.client.ClientFog;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A single short-lived model submission. No entities, player profiles, names or hitboxes. */
record Apparition(Vec3 start, Vec3 travel, float rotation, int began, int lifetime, float tilt) {
    // The alpha mask on the leg UVs thins towards the ankles.
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("whitehour", "textures/entity/apparition.png");
    private static final HumanoidModel<HumanoidRenderState> MODEL = new HumanoidModel<>(LayerDefinition.create(
            HumanoidModel.createMesh(CubeDeformation.NONE, 0), 64, 32).bakeRoot());

    static Apparition find(ClientLevel level, LocalPlayer player, RandomSource random, String id, int now) {
        float yaw = player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0, yaw);
        Vec3 side = forward.cross(Vec3.Y_AXIS).scale(random.nextBoolean() ? 1 : -1);
        Vec3 travel = switch (id) {
            case "companion" -> forward.scale(7);
            case "departing" -> forward.scale(5);
            case "crossing" -> side.scale(4);
            default -> Vec3.ZERO;
        };
        Vec3 start = switch (id) {
            case "watcher", "waiting" -> byLandmark(level, player, forward, side, id.equals("watcher"));
            case "companion" -> place(level, player, player.position().add(forward.scale(12)).add(side.scale(5)),
                    travel, false);
            case "departing" -> place(level, player, player.position().add(forward.scale(15)), travel, false);
            default -> findTrail(level, player, random, forward, side, travel, false);
        };
        if (start == null) return null;
        float rotation = travel.lengthSqr() > 0 ? (float) Math.toDegrees(Math.atan2(-travel.x, -travel.z)) : -yaw;
        int lifetime = switch (id) {
            case "pair", "watcher" -> 60;
            case "companion" -> 68;
            case "departing" -> 72;
            case "crossing" -> 44;
            case "latecomer" -> 29;
            default -> 36;
        };
        return new Apparition(start, travel, rotation, now, lifetime, id.equals("watcher") ? -5 : 8);
    }

    Apparition partner(ClientLevel level, LocalPlayer player, RandomSource random) {
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 side = forward.cross(Vec3.Y_AXIS).scale(random.nextBoolean() ? 2.4 : -2.4);
        for (int i = 0; i < 2; i++) {
            Vec3 other = place(level, player, start.add(side).add(forward), Vec3.ZERO, false);
            if (other != null) return new Apparition(other, Vec3.ZERO, rotation + 24, began + 6, 39, 18);
            side = side.reverse();
        }
        return null;
    }

    private static Vec3 byLandmark(ClientLevel level, LocalPlayer player, Vec3 forward, Vec3 side, boolean tree) {
        BlockPos center = BlockPos.containing(player.position().add(forward.scale(13)));
        int attempts = 0;
        for (BlockPos pos : BlockPos.withinBoxByManhattanDistance(center, 5, 2, 5)) {
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            var state = level.getBlockState(pos);
            boolean landmark = tree ? state.is(BlockTags.LOGS) : state.is(BlockTags.ALL_SIGNS) || state.is(BlockTags.DOORS);
            if (!landmark) continue;
            Vec3 front = Vec3.atCenterOf(pos).subtract(forward.scale(0.9));
            for (double offset : new double[]{1.1, -1.1}) {
                Vec3 point = place(level, player, front.add(side.scale(offset)), Vec3.ZERO, false);
                if (point != null) return point;
            }
            if (++attempts >= 6) break;
        }
        return null;
    }

    static Vec3 findTrail(ClientLevel level, LocalPlayer player, RandomSource random, Vec3 forward, Vec3 side,
                          Vec3 travel, boolean groundLevel) {
        for (int attempt = 0; attempt < 6; attempt++) {
            double distance = groundLevel ? 6 + random.nextInt(4) : 12 + random.nextInt(5);
            Vec3 point = player.position().add(forward.scale(distance))
                    .add(side.scale((random.nextFloat() - 0.5) * (groundLevel ? 2 : 6)));
            Vec3 start = place(level, player, point, travel, groundLevel);
            if (start != null) return start;
        }
        return null;
    }

    private static Vec3 place(ClientLevel level, LocalPlayer player, Vec3 point, Vec3 travel, boolean groundLevel) {
        // Do not suggest a way across empty air, a river or a solid wall.
        for (int dy = 2; dy >= -3; dy--) {
            Vec3 middle = new Vec3(point.x, Math.floor(point.y) + dy, point.z);
            Vec3 start = middle.subtract(travel.scale(0.5));
            if (!pathClear(level, start, travel, groundLevel)) continue;
            var sight = new ClipContext(player.getEyePosition(), middle.add(0, groundLevel ? 0.25 : 1.4, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
            if (level.clip(sight).getType() == HitResult.Type.MISS) return start;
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
            if (pos.getY() >= ClientFog.ceiling() || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    || ClientFog.nearLight(feet)) return false;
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
        Vec3 world = start.add(travel.scale(progress));
        Vec3 pos = world.subtract(context.levelState().cameraRenderState.pos);
        float distanceFade = Math.clamp(((float) pos.length() - 5) / 4, 0f, 1f);
        int alpha = Math.round(220 * distanceFade * Math.min(1, 5 * Math.min(progress, 1 - progress)));
        if (alpha < 4) return;

        var level = Minecraft.getInstance().level;
        BlockPos head = BlockPos.containing(world.add(0, 1.4, 0));
        if (level == null || !level.hasChunk(head.getX() >> 4, head.getZ() >> 4) || ClientFog.nearLight(world)) return;
        int light = LightCoordsUtil.getLightCoords(level, head);
        HumanoidRenderState state = new HumanoidRenderState();
        state.ageInTicks = age;
        state.xRot = tilt;
        state.yRot = 9f * (float) Math.sin(age * 0.09f);
        state.walkAnimationSpeed = travel.lengthSqr() > 0 ? 0.53f : 0;
        state.walkAnimationPos = progress * (float) travel.length() * 3.8f;
        var pose = context.poseStack();
        pose.pushPose();
        pose.translate(pos.x, pos.y, pos.z);
        pose.rotateDegrees(Axis.YP, rotation);
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501f, 0);
        context.submitNodeCollector().submitModel(MODEL, state, pose, RenderTypes.entityTranslucentCull(TEXTURE),
                light, OverlayTexture.NO_OVERLAY, alpha << 24 | 0x435467, null, 0);
        pose.popPose();
    }
}
