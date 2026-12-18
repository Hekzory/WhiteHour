package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.DustParticleOptions;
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

public final class WardSystem {
    private static final TagKey<Block> OPAQUE = Shelter.tag("ward_opaque");
    private static final TagKey<Block> TRANSPARENT = Shelter.tag("ward_transparent");
    private static final Map<ServerLevel, Map<Long, Set<WardLantern>>> LANTERNS = new HashMap<>();
    private static final Map<WardLantern, Long> DEADLINES = new HashMap<>();
    private static final TreeMap<Long, Set<WardLantern>> SCHEDULE = new TreeMap<>();
    static BlockEntityType<WardLantern> LANTERN_TYPE;

    private WardSystem() {}

    public static void init() {
        Identifier id = Identifier.fromNamespaceAndPath("whitehour", "ward_lantern");
        var key = ResourceKey.create(Registries.BLOCK, id);
        Block lamp = Registry.register(BuiltInRegistries.BLOCK, key, new WardLanternBlock(
                BlockBehaviour.Properties.of().setId(key).noOcclusion().strength(2.5F)
                        .sound(BlockSoundSets.LANTERN).pushReaction(PushReaction.IMMOVEABLE)));
        LANTERN_TYPE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id,
                new BlockEntityType<>(WardLantern::new, Set.of(lamp)));
        registerBlockItem(id, lamp);
        Instruments.init();
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register(WardSystem::loaded);
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register(WardSystem::unloaded);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) {
                Shelter.clear();
                LANTERNS.values().forEach(index -> index.values().forEach(set -> set.forEach(l -> schedule(l, 0))));
            }
        });
    }

    static void registerBlockItem(Identifier id, Block block) {
        var key = ResourceKey.create(Registries.ITEM, id);
        var properties = new Item.Properties().setId(key).useBlockDescriptionPrefix();
        BlockItem item = block instanceof WardLanternBlock
                ? new WardLanternItem(block, properties) : new BlockItem(block, properties);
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
        return Shelter.check(player, false);
    }

    /** Opening from the same search that established this player's protection. */
    public static BlockPos opening(ServerPlayer player) {
        return Shelter.opening(player);
    }

    /** A position has no player-specific grace period after a door opens. */
    public static boolean sheltered(ServerLevel level, BlockPos pos) {
        return WhiteHour.enabled(level) && pos.getY() < WhiteHour.ceiling() && Shelter.enclosed(level, pos);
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
        for (BlockPos lamp : nearby(level, point, WhiteHour.config().lanternRadius)) {
            if (reaches(level, lamp, point)) return true;
        }
        return false;
    }

    private static List<BlockPos> nearby(ServerLevel level, Vec3 point, int radius) {
        var index = LANTERNS.get(level);
        if (index == null) return List.of();
        List<BlockPos> result = new ArrayList<>();
        BlockPos at = BlockPos.containing(point);
        for (int x = (at.getX() - radius) >> 4; x <= (at.getX() + radius) >> 4; x++) {
            for (int z = (at.getZ() - radius) >> 4; z <= (at.getZ() + radius) >> 4; z++) {
                var chunk = index.get(ChunkPos.pack(x, z));
                if (chunk == null) continue;
                for (WardLantern lamp : chunk) {
                    BlockPos pos = lamp.getBlockPos();
                    if (lamp.active() && Vec3.atCenterOf(pos).distanceToSqr(point) <= radius * radius) result.add(pos);
                }
            }
        }
        return result;
    }

    /** Nearby visible lights for client effects. Only warded() decides protection. */
    public static List<BlockPos> lanterns(ServerPlayer player) {
        ServerLevel level = player.level();
        Vec3 eye = player.getEyePosition();
        if (!WhiteHour.enabled(level)) return List.of();
        return nearby(level, eye, 48).stream()
                .sorted(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(eye)))
                .filter(pos -> reaches(level, pos, eye)).limit(8).toList();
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
        return BlockGetter.traverseBlocks(start, target, level, (world, pos) -> {
            if (pos.equals(source)) return null;
            LevelChunk chunk = world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk != null) {
                BlockState block = chunk.getBlockState(pos);
                if (block.isAir() || block.is(TRANSPARENT)) return null;
                if (!block.is(OPAQUE) && !block.isSolidRender()) {
                    if (!block.canOcclude() && !block.hasProperty(BlockStateProperties.OPEN)) return null;
                    var hit = block.getCollisionShape(chunk, pos).clip(start, target, pos);
                    return hit == null ? null : hit.getLocation();
                }
            }
            // A ray ending exactly on this block's near face still counts as obstructed.
            return new AABB(pos).clip(start, target).orElse(target);
        }, world -> null);
    }

    static void showField(ServerPlayer player, BlockPos lamp) {
        ServerLevel level = player.level();
        Vec3 center = Vec3.atCenterOf(lamp);
        DustParticleOptions dust = new DustParticleOptions(0xffcd6e, 1.4F);
        for (int i = 0; i < 48; i++) {
            double angle = i * Math.PI / 24;
            Vec3 edge = center.add(Math.cos(angle) * WhiteHour.config().lanternRadius, 0,
                    Math.sin(angle) * WhiteHour.config().lanternRadius);
            if (reaches(level, lamp, edge)) {
                level.sendParticles(player, dust, false, false, edge.x(), edge.y(), edge.z(), 1, 0, 0, 0, 0);
            }
        }
    }

    public static void inspect(ServerPlayer player) {
        showReading(player, inspection(player.level(), player.getY(), Shelter.check(player, true), warded(player)));
    }

    static void inspectPost(ServerPlayer player, BlockPos pos) {
        showReading(player, postInspection(player.level(), pos));
    }

    static void showReading(ServerPlayer player, List<Component> lines) {
        player.sendOverlayMessage(ComponentUtils.formatList(lines, Component.literal(" · ")));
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
