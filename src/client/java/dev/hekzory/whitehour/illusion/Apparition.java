package dev.hekzory.whitehour.illusion;

import com.mojang.math.Axis;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.IllusionStats.Attempt;
import dev.hekzory.whitehour.illusion.IllusionStats.Outcome;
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
record Apparition(TrailProfile trail, float rotation, int began, int lifetime, float tilt, Attempt attempt) {
    // The alpha mask on the leg UVs thins towards the ankles.
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("whitehour", "textures/entity/apparition.png");
    private static final HumanoidModel<HumanoidRenderState> MODEL = new HumanoidModel<>(LayerDefinition.create(
            HumanoidModel.createMesh(CubeDeformation.NONE, 0), 64, 32).bakeRoot());

    static Apparition find(ClientLevel level, LocalPlayer player, RandomSource random, String id, int now, Attempt attempt) {
        float yaw = player.getYRot();
        Vec3 forward = Vec3.directionFromRotation(0, yaw);
        Vec3 side = forward.cross(Vec3.Y_AXIS).scale(random.nextBoolean() ? 1 : -1);
        Vec3 travel = switch (id) {
            case "companion" -> forward.scale(7);
            case "departing" -> forward.scale(5);
            case "crossing" -> side.scale(4);
            default -> Vec3.ZERO;
        };
        TrailProfile trail = switch (id) {
            case "watcher", "waiting" -> byLandmark(level, player, forward, side, id.equals("watcher"), attempt);
            case "companion" -> place(level, player, player.position().add(forward.scale(12)).add(side.scale(5)),
                    travel, false, attempt);
            case "departing" -> place(level, player, player.position().add(forward.scale(15)), travel, false, attempt);
            default -> findTrail(level, player, random, forward, side, travel, false, attempt);
        };
        if (trail == null) {
            attempt.reject(Outcome.TERRAIN);
            return null;
        }
        float rotation = travel.lengthSqr() > 0 ? (float) Math.toDegrees(Math.atan2(-travel.x, -travel.z)) : -yaw;
        int lifetime = switch (id) {
            case "pair", "watcher" -> 60;
            case "companion" -> 68;
            case "departing" -> 72;
            case "crossing" -> 44;
            case "latecomer" -> 29;
            default -> 36;
        };
        return new Apparition(trail, rotation, now, lifetime, id.equals("watcher") ? -5 : 8, attempt);
    }

    Apparition partner(ClientLevel level, LocalPlayer player, RandomSource random) {
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 side = forward.cross(Vec3.Y_AXIS).scale(random.nextBoolean() ? 2.4 : -2.4);
        for (int i = 0; i < 2; i++) {
            TrailProfile other = place(level, player, trail.middle().add(side).add(forward), Vec3.ZERO, false, attempt);
            if (other != null) return new Apparition(other, rotation + 24, began + 6, 39, 18, attempt);
            side = side.reverse();
        }
        return null;
    }

    private static TrailProfile byLandmark(ClientLevel level, LocalPlayer player, Vec3 forward, Vec3 side,
                                           boolean tree, Attempt attempt) {
        BlockPos center = BlockPos.containing(player.position().add(forward.scale(13)));
        int attempts = 0;
        for (BlockPos pos : BlockPos.withinBoxByManhattanDistance(center, 5, 2, 5)) {
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            var state = level.getBlockState(pos);
            boolean landmark = tree ? state.is(BlockTags.LOGS) : state.is(BlockTags.ALL_SIGNS) || state.is(BlockTags.DOORS);
            if (!landmark) continue;
            Vec3 front = Vec3.atCenterOf(pos).subtract(forward.scale(0.9));
            for (double offset : new double[]{1.1, -1.1}) {
                TrailProfile point = place(level, player, front.add(side.scale(offset)), Vec3.ZERO, false, attempt);
                if (point != null) return point;
            }
            if (++attempts >= 6) break;
        }
        if (attempts == 0) attempt.finish(Outcome.SURROUNDINGS);
        return null;
    }

    static TrailProfile findTrail(ClientLevel level, LocalPlayer player, RandomSource random, Vec3 forward, Vec3 side,
                                  Vec3 travel, boolean groundLevel, Attempt event) {
        for (int attempt = 0; attempt < 6; attempt++) {
            double distance = groundLevel ? 6 + random.nextInt(4) : 12 + random.nextInt(5);
            Vec3 point = player.position().add(forward.scale(distance))
                    .add(side.scale((random.nextFloat() - 0.5) * (groundLevel ? 2 : 6)));
            TrailProfile start = place(level, player, point, travel, groundLevel, event);
            if (start != null) return start;
        }
        return null;
    }

    private static TrailProfile place(ClientLevel level, LocalPlayer player, Vec3 point, Vec3 travel,
                                      boolean groundLevel, Attempt event) {
        for (int dy = 2; dy >= -3; dy--) {
            int floor = (int) Math.floor(point.y) + dy - 1;
            double y = support(level, point.x, floor, point.z);
            if (!Double.isFinite(y)) continue;
            Vec3 middle = new Vec3(point.x, y, point.z);
            if (!clear(level, middle, event)) continue;
            var sight = new ClipContext(player.getEyePosition(), middle.add(0, groundLevel ? 0.25 : 1.4, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
            if (level.clip(sight).getType() != HitResult.Type.MISS) continue;
            // Smoke curls use a single horizontal stride in the shader. Only the
            // humanoid model follows a changing ground height.
            var trail = TrailProfile.trace(middle, travel, groundLevel, (x, z, previous) -> {
                int base = (int) Math.ceil(previous) - 1;
                for (int block = base + 1; block >= base - 1; block--) {
                    double top = support(level, x, block, z);
                    if (Double.isFinite(top) && Math.abs(top - previous) <= 1
                            && clear(level, new Vec3(x, top, z), event)) return top;
                }
                return Double.NaN;
            });
            if (trail != null && (!groundLevel || footfallsClear(level, trail, event))) return trail;
        }
        return null;
    }

    private static boolean footfallsClear(ClientLevel level, TrailProfile trail, Attempt event) {
        // A footfall may land exactly on the outside edge of the last cell.
        for (int i = 0; i < Illusions.Passerby.COUNT; i++) {
            Vec3 feet = trail.at(i / (Illusions.Passerby.COUNT - 1.0));
            int block = (int) Math.ceil(feet.y) - 1;
            if (support(level, feet.x, block, feet.z) != feet.y || !clear(level, feet, event)) return false;
        }
        return true;
    }

    private static double support(ClientLevel level, double x, int floor, double z) {
        BlockPos pos = BlockPos.containing(x, floor, z);
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return Double.NaN;
        var block = level.getBlockState(pos);
        if (block.isAir() || !block.getFluidState().isEmpty()
                || !(block.isFaceSturdy(level, pos, Direction.UP) || block.is(Blocks.DIRT_PATH)
                || block.is(BlockTags.SLABS) || block.is(BlockTags.STAIRS))) return Double.NaN;
        return floor + TrailProfile.top(block.getCollisionShape(level, pos), x, z);
    }

    private static boolean clear(ClientLevel level, Vec3 feet, Attempt event) {
        if (feet.y >= ClientFog.ceiling() || !level.getFluidState(BlockPos.containing(feet)).isEmpty()) return false;
        // The entire torso needs clearance. Allow the leading leg to overlap
        // a riser, but never let the center of the model pass through a wall.
        if (!level.noCollision(AABB.ofSize(feet.add(0, 1.5, 0), 0.72, 0.99, 0.72))
                || !level.noCollision(AABB.ofSize(feet.add(0, 0.5, 0), 0.0001, 0.99, 0.0001))) return false;
        if (!ClientFog.nearLight(feet)) return true;
        event.blocked();
        return false;
    }

    /** Return the submitted torso for this frame, excluding the barely visible fade. */
    Vec3 submit(LevelSubmitContext context, int now) {
        float age = now - began + context.levelState().worldPartialTicks;
        float progress = age / lifetime;
        if (progress <= 0 || progress >= 1) return null;
        Vec3 world = trail.at(progress);
        Vec3 pos = world.subtract(context.levelState().cameraRenderState.pos);
        float distanceFade = Math.clamp(((float) pos.length() - 5) / 4, 0f, 1f);
        int alpha = Math.round(220 * distanceFade * Math.min(1, 5 * Math.min(progress, 1 - progress)));
        if (alpha < 4) return null;

        var level = Minecraft.getInstance().level;
        BlockPos head = BlockPos.containing(world.add(0, 1.4, 0));
        if (level == null || !level.hasChunk(head.getX() >> 4, head.getZ() >> 4)) return null;
        if (ClientFog.nearLight(world)) {
            attempt.blocked();
            return null;
        }
        var frustum = context.levelState().cameraRenderState.cullFrustum;
        var torso = world.add(0, 1, 0);
        if (frustum != null && !frustum.isVisible(AABB.ofSize(torso, 1, 2, 1))) return null;
        int light = LightCoordsUtil.getLightCoords(level, head);
        HumanoidRenderState state = new HumanoidRenderState();
        state.ageInTicks = age;
        state.xRot = tilt;
        state.yRot = 9f * (float) Math.sin(age * 0.09f);
        state.walkAnimationSpeed = trail.travel().lengthSqr() > 0 ? 0.53f : 0;
        state.walkAnimationPos = progress * (float) trail.travel().length() * 3.8f;
        var pose = context.poseStack();
        pose.pushPose();
        pose.translate(pos.x, pos.y, pos.z);
        pose.rotateDegrees(Axis.YP, rotation);
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501f, 0);
        context.submitNodeCollector().submitModel(MODEL, state, pose, RenderTypes.entityTranslucentCull(TEXTURE),
                light, OverlayTexture.NO_OVERLAY, alpha << 24 | 0x435467, null, 0);
        pose.popPose();
        attempt.finish(Outcome.PLAYED);
        return alpha >= 22 ? torso : null;
    }
}
