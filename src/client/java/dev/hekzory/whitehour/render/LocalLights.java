package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Client-thread sampling of placed lights. Only the visible snapshot goes to the renderer. */
record LocalLights(Vec3 center, float radius, float red, float green, float blue, float intensity) {
    static final int LIMIT = 12;
    private static final int RANGE = 24;
    private static final ResourceKey<Block> WARD = ResourceKey.create(Registries.BLOCK,
            Identifier.fromNamespaceAndPath(WhiteHour.ID, "ward_lantern"));
    private static final List<Block> COPPER_LANTERNS = Blocks.COPPER_LANTERN.asList();
    private static ClientLevel world;
    private static Vec3 origin;
    private static long scanned;
    private static List<BlockPos> candidates = List.of();

    static void clear() {
        world = null;
        candidates = List.of();
    }

    static List<LocalLights> capture(ClientLevel level, Vec3 eye) {
        long tick = level.getGameTime();
        if (world != level || tick < scanned || tick - scanned >= 6 || origin.distanceToSqr(eye) > 9) {
            world = level;
            origin = eye;
            scanned = tick;
            candidates = find(level, eye);
        }
        if (candidates.isEmpty()) return List.of();
        // Check the actual state and line of sight every tick, including after a door closes.
        List<LocalLights> visible = new ArrayList<>(LIMIT);
        for (BlockPos pos : candidates) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) continue;
            BlockState state = chunk.getBlockState(pos);
            if (!source(state)) continue;
            LocalLights light = state.getLightEmission() > 0
                    ? flame(pos, state) : window(level, eye, pos, visible);
            if (light != null && WardSystem.reaches(level, pos, eye)) visible.add(light);
            if (visible.size() == LIMIT) break;
        }
        return List.copyOf(visible);
    }

    private static List<BlockPos> find(ClientLevel level, Vec3 eye) {
        BlockPos at = BlockPos.containing(eye);
        int x0 = at.getX() - RANGE, x1 = at.getX() + RANGE;
        int z0 = at.getZ() - RANGE, z1 = at.getZ() + RANGE;
        int y0 = Math.max(at.getY() - 9, level.getMinY()), y1 = Math.min(at.getY() + 9, level.getMaxY());
        Comparator<BlockPos> distance = Comparator.comparingDouble(pos -> pos.distToCenterSqr(eye));
        // Keep glass from crowding out actual flames in large buildings.
        var flames = new PriorityQueue<>(distance.reversed());
        var panes = new PriorityQueue<>(distance.reversed());
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int cy = y0 >> 4; cy <= y1 >> 4; cy++) {
                    var section = chunk.getSection(level.getSectionIndexFromSectionY(cy));
                    if (section.hasOnlyAir() || !section.maybeHas(LocalLights::source)) continue;
                    for (BlockPos pos : BlockPos.betweenClosed(
                            Math.max(x0, cx * 16), Math.max(y0, cy * 16), Math.max(z0, cz * 16),
                            Math.min(x1, cx * 16 + 15), Math.min(y1, cy * 16 + 15), Math.min(z1, cz * 16 + 15))) {
                        BlockState state = section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
                        if (!source(state) || pos.distToCenterSqr(eye) > RANGE * RANGE) continue;
                        boolean glass = state.getLightEmission() == 0;
                        if (glass && level.getBrightness(LightLayer.BLOCK, pos) < 9) continue;
                        var queue = glass ? panes : flames;
                        if (queue.size() == LIMIT * 2) {
                            if (distance.compare(pos, queue.element()) >= 0) continue;
                            queue.remove();
                        }
                        queue.add(pos.immutable());
                    }
                }
            }
        }
        var result = new ArrayList<>(flames);
        result.addAll(panes);
        result.sort(distance);
        return result;
    }

    private static boolean source(BlockState state) {
        if (state.isAir()) return false;
        Block block = state.getBlock();
        if (state.getLightEmission() == 0) return block == Blocks.GLASS || block == Blocks.GLASS_PANE
                || block instanceof StainedGlassBlock || block instanceof StainedGlassPaneBlock;
        return block instanceof TorchBlock || block instanceof LanternBlock || block instanceof AbstractCandleBlock
                || block instanceof CampfireBlock || state.is(WARD);
    }

    private static LocalLights flame(BlockPos pos, BlockState state) {
        Vec3 center = Vec3.atCenterOf(pos);
        Block block = state.getBlock();
        if (state.is(WARD)) return new LocalLights(center, 3.4f, 1, 0.88f, 0.62f, state.getLightEmission() / 15f);
        if (block instanceof AbstractCandleBlock) {
            return new LocalLights(center, 1.6f, 1, 0.61f, 0.26f, 0.6f);
        }
        float radius;
        if (block instanceof CampfireBlock) {
            radius = -4; // Negative radius marks a ground-hugging pool in valley.fsh.
            center = center.add(0, -0.15, 0);
        } else if (block instanceof LanternBlock) {
            radius = 3;
            if (!state.getValue(LanternBlock.HANGING)) center = center.add(0, -0.2, 0);
        } else {
            radius = 2.3f;
            center = center.add(0, 0.2, 0);
            if (block instanceof WallTorchBlock) {
                center = center.relative(state.getValue(WallTorchBlock.FACING), -0.27).add(0, 0.22, 0);
            }
        }
        if (block == Blocks.SOUL_TORCH || block == Blocks.SOUL_WALL_TORCH
                || block == Blocks.SOUL_CAMPFIRE || block == Blocks.SOUL_LANTERN) {
            return new LocalLights(center, radius, 0.25f, 0.83f, 1, 1);
        }
        if (block == Blocks.COPPER_TORCH || block == Blocks.COPPER_WALL_TORCH || COPPER_LANTERNS.contains(block)) {
            return new LocalLights(center, radius, 0.42f, 1, 0.62f, 1);
        }
        return new LocalLights(center, radius, 1, 0.52f, 0.17f, 1);
    }

    private static LocalLights window(ClientLevel level, Vec3 eye, BlockPos pos, List<LocalLights> visible) {
        Vec3 center = Vec3.atCenterOf(pos);
        double dx = eye.x - center.x, dz = eye.z - center.z;
        Direction out = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST)
                : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        // Only project block light flowing through the window towards the observer. Ignore skylight.
        int light = level.getBrightness(LightLayer.BLOCK, pos);
        if (light < 9 || level.getBrightness(LightLayer.BLOCK, pos.relative(out.getOpposite())) <= light
                || level.getBrightness(LightLayer.BLOCK, pos.relative(out)) >= light) return null;
        for (var other : visible) {
            if (other.center.distanceToSqr(center) < 6.25) return null;
        }
        return new LocalLights(center, 2.6f, 1, 0.68f, 0.35f, (light - 6) * 0.09f);
    }
}
