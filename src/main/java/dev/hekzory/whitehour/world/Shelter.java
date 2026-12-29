package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.journal.Journal;
import dev.hekzory.whitehour.journal.Observation;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidIds;
import net.minecraft.world.phys.shapes.VoxelShape;

final class Shelter {
    private static final TagKey<Block> SEALED = tag("sealed");
    private static final TagKey<Block> PERMEABLE = tag("permeable");
    private static final TagKey<Block> DOORS = tag("doors");
    private static final Map<ServerPlayer, Shelter> CACHE = new WeakHashMap<>();
    private static AirSearch search;
    private static int depth;

    private final ServerLevel level;
    private final AirSearch.DoorGrace door = new AirSearch.DoorGrace();
    private BlockPos lastPosition;
    private BlockPos opening;
    private AirSearch.Route route;
    private long checkedAt;
    private boolean sheltered;

    private Shelter(ServerLevel level) {
        this.level = level;
    }

    static TagKey<Block> tag(String name) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("whitehour", name));
    }

    static void clear() {
        CACHE.clear();
    }

    static boolean check(ServerPlayer player, boolean inspect) {
        ServerLevel level = player.level();
        if (!WhiteHour.enabled(level) || player.getY() >= WhiteHour.ceiling()) {
            CACHE.remove(player);
            return false;
        }
        Shelter entry = CACHE.get(player);
        if (entry == null || entry.level != level) {
            entry = new Shelter(level);
            CACHE.put(player, entry);
        }
        // Sample above floor slabs, even for characters with unusual heights.
        double y = Math.min(WhiteHour.ceiling() - 0.01, player.getY() + Math.min(0.8, player.getBbHeight() / 2));
        BlockPos at = BlockPos.containing(player.getX(), y, player.getZ());
        var chunk = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
        if (chunk != null) {
            at = airProbe(at, player.getEyeY(), WhiteHour.ceiling(), player.isUnderWater(), pos -> {
                var state = chunk.getBlockState(pos);
                if (state.getFluidState().is(FluidIds.WATER)) return true;
                // Standing on a bottom hatch can leave the probe in the same cell as the floor.
                // Only lift the origin. A hatch in the roof must still seal the room below.
                return state.is(BlockTags.TRAPDOORS) && !state.getValueOrElse(BlockStateProperties.OPEN, false)
                        && aboveHatch(player.getY(), pos, state.getCollisionShape(chunk, pos));
            });
        }
        long now = WhiteHour.activeTicks();
        if (inspect || !at.equals(entry.lastPosition) || now - entry.checkedAt >= 5) {
            boolean wasInside = entry.sheltered && now - entry.checkedAt <= 5;
            entry.route = sample(level, at);
            var inlet = search.opening();
            entry.opening = inlet == null ? null : at.offset(inlet.x(), inlet.y(), inlet.z());
            entry.sheltered = entry.door.protectedAt(entry.route, now, WhiteHour.config().doorGraceSeconds * 20);
            if (wasInside && entry.opening != null && WhiteHour.phase().equals("whiteout")) {
                if (entry.route == AirSearch.Route.DOOR && entry.sheltered
                        && !level.getBlockState(entry.opening).is(BlockTags.TRAPDOORS)) {
                    Journal.observe(player, Observation.DOOR);
                } else if (entry.route == AirSearch.Route.OPEN && at.equals(entry.lastPosition) && !WardSystem.warded(player)) {
                    // An opening appeared in the room. Walking outside or letting the door grace expire doesn't count.
                    Journal.observe(player, Observation.BREACH);
                }
            }
            entry.lastPosition = at;
            entry.checkedAt = now;
        }
        return entry.sheltered;
    }

    static boolean aboveHatch(double feet, BlockPos pos, VoxelShape shape) {
        return !shape.isEmpty() && feet >= pos.getY() + shape.max(Direction.Axis.Y);
    }

    record Survey(AirSearch.Route route, BlockPos opening, int graceTicks, boolean hatch) {
        String messageKey() {
            return switch (route) {
                case SEALED -> "whitehour.ward.sealed";
                case DOOR -> hatch ? "whitehour.gauge.hatch" : "whitehour.gauge.door";
                case OPEN -> opening == null ? "whitehour.ward.exposed" : "whitehour.gauge.breach";
            };
        }
    }

    // Keep the route and the opening from the same probe, even during door grace.
    static Survey survey(ServerPlayer player) {
        check(player, true);
        var entry = CACHE.get(player);
        if (entry == null) return null;
        boolean hatch = entry.route == AirSearch.Route.DOOR && entry.opening != null
                && player.level().getBlockState(entry.opening).is(BlockTags.TRAPDOORS);
        int grace = entry.route == AirSearch.Route.DOOR
                ? entry.door.remaining(WhiteHour.activeTicks(), WhiteHour.config().doorGraceSeconds * 20) : 0;
        return new Survey(entry.route, entry.opening, grace, hatch);
    }

    // Water blocks the search, but wading through it with dry eyes does not seal a room.
    // A swimmer's eyes may share a block with the top of a partially filled water cell.
    static BlockPos airProbe(BlockPos body, double eyeY, int ceiling, boolean submerged, Predicate<BlockPos> belowAir) {
        if (submerged) return body;
        int top = Math.min(ceiling - 1, (int) Math.floor(eyeY) + 1);
        while (body.getY() < top && belowAir.test(body)) body = body.above();
        return body;
    }

    static BlockPos opening(ServerPlayer player) {
        var entry = CACHE.get(player);
        return entry == null ? null : entry.opening;
    }

    static boolean enclosed(ServerLevel level, BlockPos pos) {
        return sample(level, pos) == AirSearch.Route.SEALED;
    }

    private static AirSearch.Route sample(ServerLevel level, BlockPos pos) {
        if (search == null || depth != WhiteHour.config().penetrationDepth) {
            depth = WhiteHour.config().penetrationDepth;
            search = new AirSearch(depth);
        }
        return search.route(new Room(level, pos, WhiteHour.ceiling()));
    }

    /** The client can invalidate a visible survey marker without repeating the room search. */
    static AirSearch.Cell passage(BlockState block, LevelChunk chunk, BlockPos pos) {
        if (block.isAir()) return AirSearch.Cell.AIR;
        if (block.is(DOORS)) {
            return block.getValueOrElse(BlockStateProperties.OPEN, false)
                    ? AirSearch.Cell.OPEN_DOOR : AirSearch.Cell.CLOSED;
        }
        if (!block.is(PERMEABLE) && (block.is(SEALED)
                || block.getBlock() instanceof StainedGlassPaneBlock || !block.getFluidState().isEmpty()
                || block.isCollisionShapeFullBlock(chunk, pos))) return AirSearch.Cell.CLOSED;
        return AirSearch.Cell.AIR;
    }

    private static final class Room implements AirSearch.Room {
        private final ServerLevel level;
        private final BlockPos origin;
        private final int ceiling;
        private BlockState lastWall;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        Room(ServerLevel level, BlockPos origin, int ceiling) {
            this.level = level;
            this.origin = origin;
            this.ceiling = ceiling;
        }

        @Override
        public boolean covered(int dx, int dz, int highestY) {
            int x = origin.getX() + dx, z = origin.getZ() + dz;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            return chunk == null || chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
                    >= Math.min(ceiling - 1, origin.getY() + highestY);
        }

        @Override
        public AirSearch.Cell sample(int dx, int dy, int dz) {
            pos.setWithOffset(origin, dx, dy, dz);
            if (pos.getY() >= ceiling || pos.getY() < level.getMinY()) return AirSearch.Cell.CLOSED;
            int x = pos.getX(), z = pos.getZ();
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) return AirSearch.Cell.CLOSED;

            BlockState block = chunk.getBlockState(pos);
            if (block == lastWall) return AirSearch.Cell.CLOSED;
            var cell = passage(block, chunk, pos);
            if (cell != AirSearch.Cell.AIR) {
                // Repeated wall material is common. Only reuse static shapes within this search.
                if (cell == AirSearch.Cell.CLOSED && !block.getBlock().hasDynamicShape()) lastWall = block;
                return cell;
            }
            // Glass roofs block motion but need not block skylight. Tree canopies should let fog in.
            int roof = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            return pos.getY() > roof ? AirSearch.Cell.OUTSIDE : AirSearch.Cell.AIR;
        }
    }
}
