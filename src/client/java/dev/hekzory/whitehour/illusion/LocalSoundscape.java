package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.client.ClientFog;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static dev.hekzory.whitehour.illusion.Illusions.cue;

/** Resolve a sound to a real, nearby feature once at dispatch. Never change the block itself. */
final class LocalSoundscape {
    private static final SoundEvent LEAVES = sound("leaves");
    private static final SoundEvent GRASS = sound("grass");
    private static final SoundEvent WATER = sound("water");
    private static final SoundEvent TIMBER = sound("timber");
    private static final SoundEvent BELL = sound("false_bell");

    private enum Site { DOOR, GATE, HATCH, BARREL, STABLE, WATER, STAIRS, PLANKS, LEAVES, GRASS, GROUND }

    private LocalSoundscape() {}

    private static SoundEvent sound(String name) {
        return SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("whitehour", name));
    }

    static void play(String id, ClientLevel level, LocalPlayer player, RandomSource random, IllusionStats.Attempt event) {
        if (id.equals("bell")) {
            Vec3 side = Vec3.directionFromRotation(0, player.getYRot() + (random.nextBoolean() ? 90 : -90));
            cue(0, player.position().add(side.scale(9)).add(0, 3, 0), BELL, 0.65f, 0.95f + 0.09f * random.nextFloat());
            return;
        }

        // Reservoir sample one block per feature. A single gate should still be
        // heard in a field containing hundreds of blades of grass.
        BlockPos center = player.blockPosition();
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        BlockPos[] positions = new BlockPos[Site.values().length];
        int[] counts = new int[positions.length];
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-7, -3, -7), center.offset(7, 4, 7))) {
            double d2 = pos.distSqr(center);
            if (d2 < 9 || d2 > 49 || pos.getY() >= ClientFog.ceiling() || !loaded(level, pos)) continue;
            BlockState block = level.getBlockState(pos);
            if (block.isAir()) continue;
            Site site = identify(level, pos, block);
            if (site == null) continue;
            if (id.equals("parallel") && site != Site.STAIRS && forward.dot(Vec3.atCenterOf(pos).subtract(player.position())) > 0) {
                continue;
            }
            int index = site.ordinal();
            if (random.nextInt(++counts[index]) == 0) positions[index] = pos.immutable();
        }
        // Prefer an appropriate feature for this cue. If no door exists, a
        // player hears something that does exist here or gets a quiet spell.
        List<Site> choices = new ArrayList<>();
        int best = 0;
        for (Site site : Site.values()) {
            BlockPos pos = positions[site.ordinal()];
            int preference = priority(id, site);
            if (pos == null || preference <= 0 || preference < best) continue;
            if (ClientFog.nearLight(Vec3.atCenterOf(pos))) {
                event.blocked();
                continue;
            }
            if (site == Site.STABLE && !nearFence(level, pos)) continue;
            // A shallow ray to the centre of a floor block first hits its neighbour.
            Vec3 target = source(site, pos);
            var hit = level.clip(new ClipContext(player.getEyePosition(), target,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.MISS && !hit.getBlockPos().equals(pos)) continue;
            if (preference > best) choices.clear();
            best = preference;
            choices.add(site);
        }
        if (choices.isEmpty()) return;
        Site site = choices.get(random.nextInt(choices.size()));
        BlockPos pos = positions[site.ordinal()];
        Vec3 point = source(site, pos);
        if (id.equals("parallel") && site != Site.STAIRS) {
            walk(level, pos, player.getDirection());
            return;
        }
        switch (site) {
            case DOOR -> cue(0, point, SoundEvents.WOODEN_DOOR_CLOSE, 0.46f, 0.81f);
            case GATE -> cue(0, point, SoundEvents.FENCE_GATE_OPEN, 0.46f, 0.90f);
            case HATCH -> cue(0, point, SoundEvents.WOODEN_TRAPDOOR_OPEN, 0.44f, 0.86f);
            case BARREL -> {
                cue(0, point, SoundEvents.BARREL_OPEN, 0.44f, 0.87f);
                cue(25, point, SoundEvents.BARREL_CLOSE, 0.38f, 0.89f);
            }
            case STABLE -> cue(0, point.add(0, 0.7, 0), SoundEvents.HORSE_BREATHE, 0.65f, 0.92f);
            case WATER -> {
                cue(0, point, WATER, 0.7f, 1.05f);
                cue(14, point, positions[Site.PLANKS.ordinal()] == null ? SoundEvents.GENERIC_SPLASH
                        : SoundEvents.BOAT_PADDLE_WATER, 0.43f, 0.79f);
            }
            case STAIRS -> ascend(level, pos);
            case PLANKS -> cue(0, point, TIMBER, 0.7f, 0.92f);
            case GROUND -> walk(level, pos, player.getDirection());
            case LEAVES, GRASS -> brush(level, pos, player.getDirection(), site);
        }
    }

    private static Vec3 source(Site site, BlockPos pos) {
        return switch (site) {
            case PLANKS, STAIRS, GRASS, GROUND, WATER -> Vec3.atBottomCenterOf(pos.above()).add(0, 0.05, 0);
            default -> Vec3.atCenterOf(pos);
        };
    }

    private static int priority(String id, Site site) {
        return switch (id) {
            case "parallel" -> switch (site) {
                case STAIRS, PLANKS -> 2;
                case GROUND, GRASS -> 1;
                default -> 0;
            };
            case "creak" -> switch (site) {
                case DOOR, GATE, HATCH -> 3;
                case PLANKS, BARREL -> 2;
                case LEAVES, WATER -> 1;
                default -> 0;
            };
            case "presence" -> switch (site) {
                case STABLE, BARREL, WATER -> 3;
                case STAIRS, GROUND -> 2;
                default -> 1;
            };
            case "rustle" -> switch (site) {
                case LEAVES, GRASS -> 2;
                case WATER -> 1;
                default -> 0;
            };
            default -> 0;
        };
    }

    private static boolean nearFence(ClientLevel level, BlockPos pos) {
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-2, 0, -2), pos.offset(2, 1, 2))) {
            if (loaded(level, near) && level.getBlockState(near).is(BlockTags.FENCES)) return true;
        }
        return false;
    }

    private static Site identify(ClientLevel level, BlockPos pos, BlockState block) {
        if (block.is(BlockTags.WOODEN_DOORS)) return Site.DOOR;
        if (block.is(BlockTags.FENCE_GATES)) return Site.GATE;
        if (block.is(BlockTags.WOODEN_TRAPDOORS)) return Site.HATCH;
        if (block.is(Blocks.BARREL)) return Site.BARREL;
        if (block.is(BlockTags.LEAVES)) return Site.LEAVES;
        if (block.is(Blocks.TALL_GRASS) || block.is(Blocks.SHORT_GRASS) || block.is(Blocks.FERN)) return Site.GRASS;
        if (block.is(Blocks.HAY_BLOCK)) return Site.STABLE;
        if (!level.getBlockState(pos.above()).isAir()) return null;
        if (block.is(Blocks.WATER)) return Site.WATER;
        if (block.getBlock() instanceof StairBlock && block.getValue(StairBlock.HALF) == Half.BOTTOM) return Site.STAIRS;
        if (block.is(BlockTags.PLANKS) || block.is(BlockTags.WOODEN_SLABS)) return Site.PLANKS;
        if (block.is(Blocks.GRASS_BLOCK)) return Site.GRASS;
        return block.isFaceSturdy(level, pos, Direction.UP) || block.is(Blocks.DIRT_PATH) ? Site.GROUND : null;
    }

    private static boolean loaded(ClientLevel level, BlockPos pos) {
        return level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static void brush(ClientLevel level, BlockPos pos, Direction heading, Site site) {
        for (int i = 0; i < 3; i++, pos = pos.relative(heading)) {
            if (!loaded(level, pos) || identify(level, pos, level.getBlockState(pos)) != site) break;
            cue(i * 11, source(site, pos), site == Site.LEAVES ? LEAVES : GRASS, 0.7f - i * 0.1f, 0.95f + i * 0.04f);
        }
    }

    private static void ascend(ClientLevel level, BlockPos pos) {
        Direction up = level.getBlockState(pos).getValue(StairBlock.FACING);
        for (int i = 1; i < 4; i++) {
            BlockPos lower = pos.relative(up.getOpposite()).below();
            if (!stair(level, lower, up)) break;
            pos = lower;
        }
        for (int i = 0; i < 5; i++, pos = pos.relative(up).above()) {
            if (!stair(level, pos, up)) break;
            footfall(level, pos, i);
        }
    }

    private static boolean stair(ClientLevel level, BlockPos pos, Direction up) {
        if (!loaded(level, pos)) return false;
        var block = level.getBlockState(pos);
        return identify(level, pos, block) == Site.STAIRS && block.getValue(StairBlock.FACING) == up;
    }

    private static void walk(ClientLevel level, BlockPos pos, Direction heading) {
        for (int i = 0; i < 5; i++, pos = pos.relative(heading)) {
            if (!loaded(level, pos)) break;
            Site next = identify(level, pos, level.getBlockState(pos));
            if (next != Site.GROUND && next != Site.PLANKS && next != Site.GRASS) break;
            footfall(level, pos, i);
        }
    }

    private static void footfall(ClientLevel level, BlockPos pos, int i) {
        Vec3 feet = Vec3.atBottomCenterOf(pos.above());
        Illusions.surfaceSound(level, pos).ifPresent(sound -> cue(4 + i * 8, feet, sound.value(), 0.54f - 0.04f * i, 0.85f));
    }
}
