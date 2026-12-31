package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.Phase;
import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.Illusions;
import dev.hekzory.whitehour.world.WardLanternItem;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.BeaconBeamBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

/** Client-thread sampling of placed and carried lights. Only the visible snapshot goes to the renderer. */
record LocalLights(Vec3 center, Vec3 previous, float radius, float red, float green, float blue, float intensity,
                   Vec3 outward, float lastPulse, float pulse, float priorIntensity) {
    private static final LightBudget budget = new LightBudget();
    static final int LIMIT = LightBudget.LIMIT;
    private static final int RANGE = 32;
    private static final ResourceKey<Block> WARD = ResourceKey.create(Registries.BLOCK,
            Identifier.fromNamespaceAndPath(WhiteHour.ID, "ward_lantern"));
    private static ClientLevel world;
    private static Vec3 origin;
    private static long scanned;
    private static Sources scannedSources;
    private static List<BlockPos> candidates = List.of();

    enum Sources implements Predicate<BlockState> {
        MIST, DEW;

        static Sources forWave(WaveMotion wave) {
            // Keep all emitters while any interpolated frame can still contain mist.
            return wave.phase() == Phase.CLEAR && wave.fromStrength() == 0 && wave.strength() == 0 ? DEW : MIST;
        }

        @Override public boolean test(BlockState state) {
            // Only placed ward lanterns can catch the glint in valley.fsh, even before charging.
            return this == DEW ? state.is(WARD) : source(state);
        }
    }

    private LocalLights(Vec3 center, Vec3 previous, float radius, float red, float green, float blue, float intensity,
                        Vec3 outward, float lastPulse, float pulse) {
        this(center, previous, radius, red, green, blue, intensity, outward, lastPulse, pulse, intensity);
    }

    LocalLights fade(float from, float to) {
        if (from == 1 && to == 1) return this;
        return new LocalLights(center, previous, radius, red, green, blue, intensity * to, outward,
                lastPulse, pulse, intensity * from);
    }

    float intensity(float tick) {
        return priorIntensity + tick * (intensity - priorIntensity);
    }

    private LocalLights(Vec3 center, float radius, float red, float green, float blue, float intensity) {
        this(center, center, radius, red, green, blue, intensity, Vec3.ZERO, 0, 0);
    }

    Vec3 center(float partialTick) {
        return center == previous ? center : previous.lerp(center, partialTick);
    }

    static void clear() {
        budget.clear();
        world = null;
        candidates = List.of();
    }

    static List<ColdPane> windows(ClientLevel level, Vec3 eye) {
        return ColdPane.capture(level, eye, candidates);
    }

    static List<LocalLights> capture(ClientLevel level, Vec3 eye, Sources sources, List<BlockPos> fields) {
        long tick = level.getGameTime();
        boolean reset = world != level || scannedSources != sources || tick < scanned || origin.distanceToSqr(eye) > 16 * 16;
        if (reset) budget.clear();
        if (reset || tick - scanned >= 6
                || origin.distanceToSqr(eye) > 9) {
            world = level;
            origin = eye;
            scanned = tick;
            scannedSources = sources;
            candidates = find(level, eye, sources);
        }
        if (sources == Sources.DEW && candidates.isEmpty()) return List.of();
        // Check the actual state and line of sight every tick, including after a door closes.
        List<LocalLights> visible = new ArrayList<>(LIMIT);
        if (sources == Sources.MIST) carried(level, eye, visible);
        List<LocalLights> placed = sources == Sources.DEW ? visible : new ArrayList<>();
        for (BlockPos pos : candidates) {
            if (sources == Sources.DEW && visible.size() == LIMIT) break;
            if (sources == Sources.MIST && (pos.distToCenterSqr(eye) > 30 * 30
                    || Math.abs(pos.getY() + 0.5 - eye.y) > 13)) continue;
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) continue;
            BlockState state = chunk.getBlockState(pos);
            if (!sources.test(state)) continue;
            if (sources == Sources.MIST && state.is(WARD) && state.getLightEmission() == 15) fields.add(pos);
            if (visible.size() == LIMIT) continue;
            LocalLights light = state.getLightEmission() > 0
                    ? flame(pos, state) : window(level, eye, pos, state, placed);
            if (light != null && WardSystem.reaches(level, pos, eye)) placed.add(light);
        }
        if (sources == Sources.DEW) return List.copyOf(visible);
        budget.select(placed, eye, visible);
        // The private glimmer never displaces a real light or emits the two-pulse signal.
        var glow = Illusions.light(level, eye, visible.size() < LIMIT);
        if (glow != null && glow.gain() > 0) {
            visible.add(new LocalLights(glow.point(), glow.previous(), 0.96f, 0.34f, 1, 0.82f,
                    -2.35f * glow.gain(), Vec3.ZERO, 0, 0));
            if (Double.isFinite(glow.surface()) && visible.size() < LIMIT) {
                Vec3 reflection = new Vec3(glow.point().x, glow.surface(), glow.point().z);
                visible.add(new LocalLights(reflection, -0.75f, 0.33f, 0.9f, 0.85f, glow.gain()));
            }
        }
        return List.copyOf(visible);
    }

    private static void carried(ClientLevel level, Vec3 eye, List<LocalLights> visible) {
        var client = Minecraft.getInstance();
        int range = Math.min(30, ClientFog.visibilityBlocks());
        long now = level.getGameTime();
        int signals = 0;
        for (var player : level.players()) {
            if (player == client.getCameraEntity() && client.options.getCameraType().isFirstPerson()) continue;
            if (!player.isAlive() || player.isSpectator() || player.isInvisible() || player.isInvisibleTo(client.player)
                    || player.isSleeping() || player.distanceToSqr(eye) > (range + 2) * (range + 2)) continue;
            for (var hand : InteractionHand.values()) {
                if (!(player.getItemInHand(hand).getItem() instanceof WardLanternItem)) continue;
                var signal = WardLanternItem.signal(player);
                var arm = hand.asArm(player.getMainArm());
                boolean raising = signal != null && signal.hand() == hand;
                float lift = raising ? signal.lift(now, 0) : 0;
                if (visible.size() == LIMIT && lift == 0) continue;
                Vec3 flame = new LanternPose(arm, lift).flame(player, 1);
                double distance = flame.distanceTo(eye);
                if (distance >= range || !WardSystem.reaches(level, flame, eye)
                        || !WardSystem.reaches(level, flame, player.getEyePosition())) continue;
                float lastLift = raising ? signal.lift(now - 1, 0) : 0;
                Vec3 last = new LanternPose(arm, lastLift).flame(player, 0);
                if (last.distanceToSqr(flame) > 4 || !WardSystem.reaches(level, last, eye)) last = flame;
                float fade = Math.clamp((range - (float) distance) / 6, 0, 1);
                // Negative intensity tells the shader to retain a small, bright core in deep mist.
                Vec3 aim = raising ? Vec3.directionFromRotation(0, player.getPreciseBodyRotation(1)) : Vec3.ZERO;
                var light = new LocalLights(flame, last, 1.5f + 0.7f * lift, 1, 0.75f, 0.37f,
                        -(1.3f + lift) * fade, aim, raising ? signal.pulse(now - 1, 0) : 0,
                        raising ? signal.pulse(now, 0) : 0);
                // Reserve the front of the list for visible signals, including
                // between pulses. Dual-wielded lamps can fill it before we see one.
                if (lift > 0) {
                    if (visible.size() == LIMIT) visible.removeLast();
                    visible.add(signals++, light);
                    if (signals == LIMIT) return;
                } else visible.add(light);
            }
        }
    }

    private static List<BlockPos> find(ClientLevel level, Vec3 eye, Sources sources) {
        var search = new Search(level, eye, sources);
        BlockPos at = BlockPos.containing(eye);
        int x0 = at.getX() - RANGE, x1 = at.getX() + RANGE;
        int z0 = at.getZ() - RANGE, z1 = at.getZ() + RANGE;
        int y0 = Math.max(at.getY() - 15, level.getMinY()), y1 = Math.min(at.getY() + 15, level.getMaxY());
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int cy = y0 >> 4; cy <= y1 >> 4; cy++) {
                    var section = chunk.getSection(level.getSectionIndexFromSectionY(cy));
                    if (section.hasOnlyAir() || !section.maybeHas(sources)) continue;
                    search.scan(section, Math.max(x0, cx * 16), Math.max(y0, cy * 16), Math.max(z0, cz * 16),
                            Math.min(x1, cx * 16 + 15), Math.min(y1, cy * 16 + 15), Math.min(z1, cz * 16 + 15));
                }
            }
        }
        var result = new ArrayList<>(search.flames);
        result.sort(search.distance);
        // Prefer a stable representative of adjoining glass blocks. Sorting
        // by distance here would shift the same illuminated window every step.
        result.addAll(search.panes.stream().sorted().toList());
        return result;
    }

    private static final class Search {
        private static final List<Block> COPPER_LANTERNS = Blocks.COPPER_LANTERN.asList();
        final ClientLevel level;
        final Vec3 eye;
        final Sources sources;
        final Comparator<BlockPos> distance;
        final PriorityQueue<BlockPos> flames, panes;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        Search(ClientLevel level, Vec3 eye, Sources sources) {
            this.level = level;
            this.eye = eye;
            this.sources = sources;
            distance = Comparator.comparingDouble((BlockPos p) -> p.distToCenterSqr(eye)).thenComparing(Comparator.naturalOrder());
            // Keep glass from crowding out actual flames in large buildings.
            flames = new PriorityQueue<>(distance.reversed());
            panes = new PriorityQueue<>(distance.reversed());
        }

        void scan(LevelChunkSection section, int x0, int y0, int z0, int x1, int y1, int z1) {
            // Only update the position for actual sources. Most cells are air or terrain.
            int center = (int) Math.floor(eye.x);
            for (int z = z0; z <= z1; z++) {
                double dz = z + 0.5 - eye.z;
                int span = (int) Math.sqrt(Math.max(0, RANGE * RANGE - dz * dz)) + 1;
                int begin = Math.max(x0, center - span), end = Math.min(x1, center + span);
                for (int y = y0; y <= y1; y++) {
                    for (int x = begin; x <= end; x++) {
                        BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                        if (!sources.test(state)) continue;
                        pos.set(x, y, z);
                        if (pos.distToCenterSqr(eye) > RANGE * RANGE) continue;
                        boolean glass = state.getLightEmission() == 0;
                        if (glass && level.getBrightness(LightLayer.BLOCK, pos) < 9
                                && !(ClientFog.sheltered() && pos.distToCenterSqr(eye) <= 49)) continue;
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
    }

    static boolean glass(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.GLASS || block == Blocks.GLASS_PANE
                || block instanceof StainedGlassBlock || block instanceof StainedGlassPaneBlock;
    }

    private static boolean source(BlockState state) {
        if (state.isAir()) return false;
        Block block = state.getBlock();
        if (state.getLightEmission() == 0) return glass(state);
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
        if (block == Blocks.COPPER_TORCH || block == Blocks.COPPER_WALL_TORCH || Search.COPPER_LANTERNS.contains(block)) {
            return new LocalLights(center, radius, 0.42f, 1, 0.62f, 1);
        }
        return new LocalLights(center, radius, 1, 0.52f, 0.17f, 1);
    }

    private static LocalLights window(ClientLevel level, Vec3 eye, BlockPos pos, BlockState state,
                                      List<LocalLights> visible) {
        int light = level.getBrightness(LightLayer.BLOCK, pos);
        if (light < 9) return null;
        // Look for a light gradient normal to the wall. A neighbouring glass
        // block beside this one is part of the window, not the room behind it.
        Direction out = null;
        for (var dir : Direction.Plane.HORIZONTAL) {
            BlockPos outer = pos.relative(dir);
            BlockPos inner = pos.relative(dir.getOpposite());
            if (!level.hasChunk(outer.getX() >> 4, outer.getZ() >> 4)
                    || !level.hasChunk(inner.getX() >> 4, inner.getZ() >> 4)
                    || !level.getBlockState(outer).isAir()
                    || level.getBrightness(LightLayer.BLOCK, outer) >= light
                    || level.getBrightness(LightLayer.BLOCK, inner) <= light) continue;
            var back = level.getBlockState(inner);
            if (back.getLightEmission() == 0 && source(back)) continue;
            out = dir;
            break;
        }
        if (out == null) return null;
        boolean pane = state.is(Blocks.GLASS_PANE) || state.getBlock() instanceof StainedGlassPaneBlock;
        Vec3 face = Vec3.atCenterOf(pos).relative(out, pane ? 0.0625 : 0.5);
        if ((eye.x - face.x) * out.getStepX() + (eye.z - face.z) * out.getStepZ() <= 0) return null;
        float red = 1, green = 0.79f, blue = 0.53f;
        boolean dyed = state.getBlock() instanceof BeaconBeamBlock;
        if (state.getBlock() instanceof BeaconBeamBlock glass) {
            int color = glass.getColor();
            red = transmission(color >> 16);
            green = transmission(color >> 8);
            blue = transmission(color);
        }
        for (var other : visible) {
            if (other.outward.equals(out.getUnitVec3()) && other.red == red && other.green == green && other.blue == blue
                    && other.center.distanceToSqr(face) < 3.9) return null;
        }
        return new LocalLights(face, face, 2.6f, red, green, blue, (light - 6) * (dyed ? 0.115f : 0.044f),
                out.getUnitVec3(), 0, 0);
    }

    private static float transmission(int channel) {
        return 0.08f + 0.92f * ((channel & 255) / 255f);
    }
}
