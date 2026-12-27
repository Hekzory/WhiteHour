package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.InstrumentReading;
import dev.hekzory.whitehour.InstrumentReading.Source;
import dev.hekzory.whitehour.WhiteHour;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class WardSystem {
    private static final TagKey<Block> OPAQUE = Shelter.tag("ward_opaque");
    private static final TagKey<Block> TRANSPARENT = Shelter.tag("ward_transparent");
    private static final Map<ServerLevel, Map<Long, Set<WardLantern>>> LANTERNS = new HashMap<>();
    private static final Map<WardLantern, Long> DEADLINES = new HashMap<>();
    private static final TreeMap<Long, Set<WardLantern>> SCHEDULE = new TreeMap<>();
    static BlockEntityType<WardLantern> LANTERN_TYPE;

    private WardSystem() {}

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(WardBoundary.TYPE, WardBoundary.CODEC);
        Identifier id = Identifier.fromNamespaceAndPath("whitehour", "ward_lantern");
        var key = ResourceKey.create(Registries.BLOCK, id);
        Block lamp = Registry.register(BuiltInRegistries.BLOCK, key, new WardLanternBlock(
                BlockBehaviour.Properties.of().setId(key).noOcclusion().strength(2.5F)
                        .sound(BlockSoundSets.LANTERN).pushReaction(PushReaction.IMMOVEABLE)));
        LANTERN_TYPE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id,
                new BlockEntityType<>(WardLantern::new, Set.of(lamp)));
        registerBlockItem(id, lamp, WardLanternItem::new);
        Instruments.init(lamp);
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register(WardSystem::loaded);
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register(WardSystem::unloaded);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) {
                Shelter.clear();
                LANTERNS.values().forEach(WardSystem::recheck);
            }
        });
    }

    private static void recheck(Map<Long, Set<WardLantern>> index) {
        index.values().forEach(set -> set.forEach(lamp -> schedule(lamp, 0)));
    }

    public static void dimensionsChanged(List<String> previous) {
        LANTERNS.forEach((level, index) -> {
            if (previous.contains(level.dimension().identifier().toString()) != WhiteHour.enabled(level)) recheck(index);
        });
    }

    static void registerBlockItem(Identifier id, Block block, BiFunction<Block, Item.Properties, BlockItem> factory) {
        var key = ResourceKey.create(Registries.ITEM, id);
        var properties = new Item.Properties().setId(key).useBlockDescriptionPrefix();
        BlockItem item = factory.apply(block, properties);
        item.registerBlocks(Item.BY_BLOCK, item);
        Registry.register(BuiltInRegistries.ITEM, key, item);
        var tab = ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("functional_blocks"));
        CreativeModeTabEvents.modifyOutputEvent(tab).register(output -> output.accept(block));
    }

    private static void loaded(BlockEntity entity, ServerLevel level) {
        if (!(entity instanceof WardLantern lamp)) return;
        LANTERNS.computeIfAbsent(level, key -> new HashMap<>())
                .computeIfAbsent(ChunkPos.pack(lamp.getBlockPos()), key -> new HashSet<>()).add(lamp);
        // Wait until chunk loading has finished before checking the support.
        schedule(lamp, 0);
    }

    private static void unloaded(BlockEntity entity, ServerLevel level) {
        if (!(entity instanceof WardLantern lamp)) return;
        schedule(lamp, -1);
        var index = LANTERNS.get(level);
        if (index == null) return;
        long key = ChunkPos.pack(lamp.getBlockPos());
        var chunk = index.get(key);
        if (chunk != null && chunk.remove(lamp) && chunk.isEmpty()) index.remove(key);
        if (index.isEmpty()) LANTERNS.remove(level);
    }

    static void schedule(WardLantern lamp, long deadline) {
        Long previous = DEADLINES.remove(lamp);
        if (previous != null) {
            var batch = SCHEDULE.get(previous);
            if (batch != null && batch.remove(lamp) && batch.isEmpty()) SCHEDULE.remove(previous);
        }
        if (deadline >= 0) {
            DEADLINES.put(lamp, deadline);
            SCHEDULE.computeIfAbsent(deadline, t -> new HashSet<>()).add(lamp);
        }
    }

    public static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) WardLanternItem.tick(player);
        Instruments.tick(server);
        while (!SCHEDULE.isEmpty() && SCHEDULE.firstKey() <= WhiteHour.clearTicks()) {
            for (WardLantern lamp : SCHEDULE.pollFirstEntry().getValue()) {
                DEADLINES.remove(lamp);
                if (lamp.getLevel() instanceof ServerLevel level && !lamp.isRemoved()
                        && level.getChunkSource().getChunkNow(lamp.getBlockPos().getX() >> 4,
                        lamp.getBlockPos().getZ() >> 4) != null) lamp.refresh(level);
            }
        }
    }

    public static void clear() {
        Instruments.clear();
        LANTERNS.clear();
        DEADLINES.clear();
        SCHEDULE.clear();
        Shelter.clear();
    }

    public static void warn(MinecraftServer server) {
        Instruments.warn(server);
    }

    public static boolean sheltered(ServerPlayer player) {
        return sheltered(player, false);
    }

    public static boolean sheltered(ServerPlayer player, boolean inspect) {
        return Shelter.check(player, inspect);
    }

    /** Opening from the same search that established this player's protection. */
    public static BlockPos opening(ServerPlayer player) {
        return Shelter.opening(player);
    }

    /** A position has no player-specific grace period after a door opens. */
    public static boolean sheltered(ServerLevel level, BlockPos pos) {
        return WhiteHour.enabled(level) && pos.getY() < WhiteHour.ceiling() && Shelter.enclosed(level, pos);
    }

    public static boolean allowsMist(Level level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && Shelter.passage(chunk.getBlockState(pos), chunk, pos) != AirSearch.Cell.CLOSED;
    }

    public static Source instrument(BlockState state) {
        if (state.getBlock() instanceof GaugePostBlock) return Source.POST;
        return state.getBlock() instanceof WardLanternBlock ? Source.LANTERN : null;
    }

    public static boolean surveying(Player player) {
        return player.isAlive() && !player.isSpectator() && player.isHolding(stack ->
                stack.getItem() instanceof BlockItem item && item.getBlock() instanceof GaugePostBlock);
    }

    public static boolean warded(ServerPlayer player) {
        return warded(player.level(), player.getBoundingBox().getCenter());
    }

    public static boolean warded(ServerLevel level, Vec3 point) {
        if (!WhiteHour.enabled(level)) return false;
        return anyNearby(level, point, WhiteHour.config().lanternRadius, lamp -> reaches(level, lamp, point));
    }

    // Stop at the first protecting lamp. Only the visual snapshot needs a sorted list.
    private static boolean anyNearby(ServerLevel level, Vec3 point, int radius, Predicate<BlockPos> match) {
        var index = LANTERNS.get(level);
        if (index == null) return false;
        BlockPos at = BlockPos.containing(point);
        for (int x = (at.getX() - radius) >> 4; x <= (at.getX() + radius) >> 4; x++) {
            for (int z = (at.getZ() - radius) >> 4; z <= (at.getZ() + radius) >> 4; z++) {
                var chunk = index.get(ChunkPos.pack(x, z));
                if (chunk == null) continue;
                for (WardLantern lamp : chunk) {
                    BlockPos pos = lamp.getBlockPos();
                    if (lamp.active() && pos.distToCenterSqr(point) <= radius * radius && match.test(pos)) return true;
                }
            }
        }
        return false;
    }

    /** Nearby visible lights for client effects. Only warded() decides protection. */
    public static List<BlockPos> lanterns(ServerPlayer player) {
        ServerLevel level = player.level();
        if (!WhiteHour.enabled(level) || !LANTERNS.containsKey(level)) return List.of();
        Vec3 eye = player.getEyePosition();
        List<BlockPos> lights = new ArrayList<>();
        anyNearby(level, eye, 48, pos -> {
            lights.add(pos);
            return false;
        });
        return nearestVisible(lights, eye, pos -> reaches(level, pos, eye));
    }

    static List<BlockPos> nearestVisible(List<BlockPos> lights, Vec3 eye, Predicate<BlockPos> reachesEye) {
        if (lights.isEmpty()) return List.of();
        // Break ties before truncation, independent of the load order within a chunk.
        lights.sort(Comparator.comparingDouble((BlockPos pos) -> pos.distToCenterSqr(eye))
                .thenComparing(Comparator.naturalOrder()));
        List<BlockPos> visible = new ArrayList<>(Math.min(8, lights.size()));
        for (BlockPos pos : lights) {
            if (reachesEye.test(pos)) visible.add(pos);
            if (visible.size() == 8) break;
        }
        return List.copyOf(visible);
    }

    public static boolean reaches(Level level, BlockPos source, Vec3 target) {
        return obstruction(level, source, Vec3.atCenterOf(source), target) == null;
    }

    /** Carried lights have no block of their own. Test the first block too. */
    public static boolean reaches(Level level, Vec3 source, Vec3 target) {
        return obstruction(level, null, source, target) == null;
    }

    /** Distance from the lamp centre to the first barrier, or infinity if the ray is clear. */
    public static double obstructionDistance(Level level, BlockPos source, Vec3 target) {
        Vec3 start = Vec3.atCenterOf(source);
        Vec3 hit = obstruction(level, source, start, target);
        return hit == null ? Double.POSITIVE_INFINITY : start.distanceTo(hit);
    }

    /** Both the protection test and client shadows stop at the edge of loaded terrain. */
    private static Vec3 obstruction(Level level, BlockPos source, Vec3 start, Vec3 target) {
        return obstruction(source, start, target, pos -> barrier(
                level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4), pos));
    }

    // An empty shape passes light. Null means a hard stop, including missing chunks.
    // Keep that distinct from collision shapes, which need an exact ray intersection.
    static VoxelShape barrier(LevelChunk chunk, BlockPos pos) {
        if (chunk == null) return null;
        BlockState block = chunk.getBlockState(pos);
        if (block.isAir() || block.is(TRANSPARENT)) return Shapes.empty();
        if (block.is(OPAQUE) || block.isSolidRender()) return null;
        if (!block.canOcclude() && !block.hasProperty(BlockStateProperties.OPEN)) return Shapes.empty();
        return block.getCollisionShape(chunk, pos);
    }

    static Vec3 obstruction(BlockPos source, Vec3 start, Vec3 target, Function<BlockPos, VoxelShape> barriers) {
        return BlockGetter.traverseBlocks(start, target, barriers, (lookup, pos) -> {
            if (pos.equals(source)) return null;
            VoxelShape shape = lookup.apply(pos);
            if (shape == Shapes.empty()) return null;
            // A ray ending exactly on this block's near face still counts as obstructed.
            if (shape == null) return new AABB(pos).clip(start, target).orElse(target);
            var hit = shape.clip(start, target, pos);
            return hit == null ? null : hit.getLocation();
        }, ignored -> null);
    }

    static void showField(ServerPlayer player, BlockPos lamp) {
        if (!ServerPlayNetworking.canSend(player, WardBoundary.TYPE)) return;
        ServerLevel level = player.level();
        var boundary = WardBoundary.trace(level.dimension().identifier(), lamp, WhiteHour.config().lanternRadius,
                point -> reaches(level, lamp, point));
        if (boundary.mask() != 0) ServerPlayNetworking.send(player, boundary);
    }

    public static Component inspect(ServerPlayer player) {
        var lines = inspection(player.level(), player.getY(), Shelter.check(player, true), warded(player));
        return ComponentUtils.formatList(lines, Component.literal(" · "));
    }

    static void inspectPost(ServerPlayer player, BlockPos pos) {
        var lines = postInspection(player.level(), pos);
        if (lines.size() == 1) {
            showBlock(player, Source.POST, pos, lines.getFirst(), Component.empty(), 0);
        } else {
            var detail = Component.translatable("whitehour.hud.post", lines.get(1), WhiteHour.ceiling());
            showBlock(player, Source.POST, pos, lines.get(2), detail, 0);
        }
    }

    static void showBlock(ServerPlayer player, Source source, BlockPos pos, Component title, Component detail, long until) {
        send(player, source, InteractionHand.MAIN_HAND, pos, null, title, detail, until);
    }

    static void send(ServerPlayer player, Source source, InteractionHand hand, BlockPos pos, BlockPos opening,
                     Component title, Component detail, long until) {
        if (ServerPlayNetworking.canSend(player, InstrumentReading.TYPE)) {
            ServerPlayNetworking.send(player, new InstrumentReading(player.level().dimension().identifier(),
                    source, hand, pos, opening, title, detail, until));
        }
    }

    static List<Component> postInspection(ServerLevel level, BlockPos pos) {
        return inspection(level, pos.getY(), sheltered(level, pos), warded(level, Vec3.atCenterOf(pos)));
    }

    private static List<Component> inspection(ServerLevel level, double y, boolean sealed, boolean ward) {
        if (!WhiteHour.enabled(level)) return List.of(Component.translatable("whitehour.ward.outside"));
        return List.of(Component.translatable("whitehour.ward.inspect", WhiteHour.ceiling()),
                Component.translatable(y >= WhiteHour.ceiling() ? "whitehour.ward.high"
                        : sealed ? "whitehour.ward.sealed" : "whitehour.ward.exposed"),
                Component.translatable(ward ? "whitehour.ward.protected" : "whitehour.ward.unprotected"));
    }
}
