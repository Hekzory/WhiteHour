package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.render.mixin.ClientLevelAccessor;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.BiomeTags;

/** Keep the shadow faces and their positions together across the client/render thread boundary. */
record Atmosphere(RoofMap terrain, List<BlockPos> wards, int directWards, int radius, WardShadows.Snapshot shadows,
                  List<LocalLights> lights, float forest, float coast, float flash, boolean surveying, RoomMist room,
                  RoomMist priorRoom, List<ColdPane> windows, GlassDepth glass) {
    private static volatile Atmosphere current;
    private static ClientLevel world;
    private static int refresh;

    static Atmosphere current() {
        return current;
    }

    static void clear() {
        world = null;
        current = null;
        WardShadows.clear();
        GlassDepth.clear();
        LocalLights.clear();
        HearthParticles.reset();
    }

    private static void droplets(ClientLevel level, BlockPos center, float moisture) {
        var random = java.util.concurrent.ThreadLocalRandom.current();
        if (random.nextFloat() >= moisture * 0.22f) return;
        for (int i = 0; i < 4; i++) {
            var pos = center.offset(random.nextInt(17) - 8, 2, random.nextInt(17) - 8);
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) continue;
            for (int j = 0; j < 10 && pos.getY() < ClientFog.ceiling(); j++, pos = pos.above()) {
                var state = chunk.getBlockState(pos);
                if (state.isAir()) continue;
                if (state.is(BlockTags.LEAVES) && chunk.getBlockState(pos.below()).isAir()) {
                    level.addParticle(ParticleTypes.DRIPPING_WATER, pos.getX() + random.nextDouble(),
                            pos.getY() - 0.05, pos.getZ() + random.nextDouble(), 0, 0, 0);
                    return;
                }
                break;
            }
        }
    }

    static void tick(Minecraft client) {
        var level = client.level;
        if (world != level) clear();
        var wards = ClientFog.lanterns();
        boolean survey = !wards.isEmpty() && client.player != null && WardSystem.surveying(client.player);
        var wave = ClientFog.motion();
        boolean mist = wave.strength() > 0 || ClientFog.afterglow() > 0;
        if (level == null || client.player == null || (!mist && !survey)) {
            if (world != null) clear();
            return;
        }
        if (client.isPaused()) return;
        world = level;
        var last = current;
        var pos = client.player.blockPosition();
        float moisture = Math.max(ClientFog.afterglow(), ClientFog.retreatProgress());
        if (moisture > 0 && pos.getY() < ClientFog.ceiling()) droplets(level, pos, moisture);
        // The server ranks by distance, but moving past a pair must not invalidate both shadow maps.
        if (wards.size() > 1) wards = wards.stream().sorted().toList();
        int radius = ClientFog.lanternRadius();
        int direct = wards.size();
        if (!mist) {
            var shadows = WardShadows.capture(level, wards, radius);
            LocalLights.clear();
            current = new Atmosphere(null, wards, direct, radius, shadows, List.of(), 0, 0, 0, true,
                    RoomMist.OUTSIDE, RoomMist.OUTSIDE, List.of(), null);
            return;
        }
        var eye = client.gameRenderer.mainCamera().position();
        var at = BlockPos.containing(eye);
        var terrain = RoofMap.capture(level, at, last == null ? null : last.terrain, ++refresh % 8 == 0);
        // Either transparency mode can leave the window in scene depth.
        // The shader checks for a face hit before extending the ray.
        var glass = wave.strength() == 0 ? null
                : GlassDepth.capture(level, at, last == null ? null : last.glass,
                        last == null || last.terrain == null || refresh % 6 == 0);
        var priorRoom = last == null || last.terrain == null ? null : last.room;
        var room = RoomMist.tick(level, eye, priorRoom);
        var nearby = new ArrayList<BlockPos>();
        var lights = LocalLights.capture(level, eye, LocalLights.Sources.forWave(wave), nearby);
        wards = WardShadows.fields(wards, nearby);
        var shadows = WardShadows.capture(level, wards, radius);
        HearthParticles.tick(client);
        float forest = 0, coast = 0;
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
            var biome = level.getBiome(pos);
            if (biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_FOREST)) forest = 1;
            if (biome.is(BiomeTags.IS_BEACH) || biome.is(BiomeTags.IS_RIVER) || biome.is(BiomeTags.IS_OCEAN)) coast = 1;
        }
        if (last != null && last.terrain != null) {
            forest = last.forest + 0.06f * (forest - last.forest);
            coast = last.coast + 0.06f * (coast - last.coast);
        }
        float flash = Math.clamp(((ClientLevelAccessor) level).whitehour$skyFlashTime() * 0.5f, 0, 1);
        current = new Atmosphere(terrain, wards, direct, radius, shadows, lights, forest, coast, flash, survey, room,
                priorRoom, LocalLights.windows(level, eye), glass);
    }
}
