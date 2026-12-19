package dev.hekzory.whitehour.illusion;

import java.util.EnumSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.Vec3;

/** The server checks for a plausible setting. The listener still checks the exact source and sight line. */
public enum IllusionSite {
    DOOR, GATE, HATCH, BARREL, STABLE, WATER, STAIRS, PLANKS, LEAVES, GRASS, STONE, GROUND, TREE, SIGN;

    public static boolean loaded(Level level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    public static IllusionSite identify(Level level, BlockPos pos, BlockState block) {
        if (block.isAir()) return null;
        if (block.is(BlockTags.WOODEN_DOORS)) return DOOR;
        if (block.is(BlockTags.FENCE_GATES)) return GATE;
        if (block.is(BlockTags.WOODEN_TRAPDOORS)) return HATCH;
        if (block.is(Blocks.BARREL)) return BARREL;
        if (block.is(BlockTags.LEAVES)) return LEAVES;
        if (block.is(Blocks.TALL_GRASS) || block.is(Blocks.SHORT_GRASS) || block.is(Blocks.FERN)) return GRASS;
        if (block.is(Blocks.HAY_BLOCK)) return STABLE;
        if (!level.getBlockState(pos.above()).isAir()) return null;
        if (block.is(Blocks.WATER)) return WATER;
        if (block.getBlock() instanceof StairBlock && block.getValue(StairBlock.HALF) == Half.BOTTOM) return STAIRS;
        if (block.is(BlockTags.PLANKS) || block.is(BlockTags.WOODEN_SLABS)) return PLANKS;
        if (block.is(Blocks.GRASS_BLOCK)) return GRASS;
        if (block.is(BlockTags.BASE_STONE_OVERWORLD)) return STONE;
        return block.isFaceSturdy(level, pos, Direction.UP) || block.is(Blocks.DIRT_PATH) ? GROUND : null;
    }

    public static boolean nearFence(Level level, BlockPos pos) {
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-2, 0, -2), pos.offset(2, 1, 2))) {
            if (loaded(level, near) && level.getBlockState(near).is(BlockTags.FENCES)) return true;
        }
        return false;
    }

    // Only on a due encounter, never on a movement update. Use the same search
    // boxes as LocalSoundscape and Apparition, without requesting any chunks.
    public static Set<IllusionSite> survey(ServerPlayer player, boolean landmarks, int ceiling) {
        var sites = EnumSet.noneOf(IllusionSite.class);
        var level = player.level();
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        if (landmarks) {
            BlockPos center = BlockPos.containing(player.position().add(forward.scale(13)));
            for (var pos : BlockPos.betweenClosed(center.offset(-5, -2, -5), center.offset(5, 2, 5))) {
                if (pos.getY() >= ceiling || !loaded(level, pos)) continue;
                var state = level.getBlockState(pos);
                if (state.is(BlockTags.LOGS)) sites.add(TREE);
                if (state.is(BlockTags.ALL_SIGNS) || state.is(BlockTags.DOORS)) sites.add(SIGN);
                if (sites.size() == 2) break;
            }
        } else {
            BlockPos center = player.blockPosition();
            for (var pos : BlockPos.betweenClosed(center.offset(-7, -3, -7), center.offset(7, 4, 7))) {
                double d2 = pos.distSqr(center);
                if (d2 < 9 || d2 > 49 || pos.getY() >= ceiling || !loaded(level, pos)) continue;
                var site = identify(level, pos, level.getBlockState(pos));
                if (site == null || sites.contains(site)) continue;
                if (site == STABLE && !nearFence(level, pos)) continue;
                sites.add(site);
            }
        }
        return sites;
    }

    /** Zero rules out impossible settings. Higher weights favour distinctive landmarks over generic ground. */
    public static int weight(String cue, Set<IllusionSite> sites) {
        return switch (cue) {
            case "watcher" -> sites.contains(TREE) ? 4 : 0;
            case "waiting" -> sites.contains(SIGN) ? 4 : 0;
            case "rustle" -> sites.contains(LEAVES) || sites.contains(WATER) ? 3 : sites.contains(GRASS) ? 1 : 0;
            case "parallel" -> sites.contains(STAIRS) || sites.contains(PLANKS) ? 3
                    : sites.contains(GROUND) || sites.contains(GRASS) || sites.contains(STONE) ? 1 : 0;
            case "creak" -> sites.contains(DOOR) || sites.contains(GATE) || sites.contains(HATCH) ? 4
                    : sites.contains(PLANKS) || sites.contains(BARREL) ? 2 : 0;
            case "presence" -> sites.contains(STABLE) || sites.contains(WATER) ? 4 : sites.isEmpty() ? 0 : 1;
            case "rockfall" -> sites.contains(STONE) ? 3 : 0;
            default -> 1;
        };
    }
}
