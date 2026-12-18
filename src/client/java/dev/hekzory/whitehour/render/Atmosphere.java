package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.render.mixin.ClientLevelAccessor;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BiomeTags;

/** Keep the shadow faces and their positions together across the client/render thread boundary. */
record Atmosphere(RoofMap terrain, List<BlockPos> wards, int radius, byte[] shadows,
                  List<LocalLights> lights, float forest, float coast, float flash, boolean surveying, RoomMist room) {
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
        LocalLights.clear();
    }

    static void tick(Minecraft client) {
        var level = client.level;
        if (world != level) clear();
        var wards = ClientFog.lanterns();
        boolean survey = !wards.isEmpty() && client.player != null && WardSystem.surveying(client.player);
        boolean mist = ClientFog.strength() > 0 || ClientFog.afterglow() > 0;
        if (level == null || client.player == null || (!mist && !survey)) {
            if (world != null) clear();
            return;
        }
        if (client.isPaused()) return;
        world = level;
        var last = current;
        var pos = client.player.blockPosition();
        // The server ranks by distance, but moving past a pair must not invalidate both shadow maps.
        if (wards.size() > 1) wards = wards.stream().sorted().toList();
        int radius = ClientFog.lanternRadius();
        var shadows = WardShadows.capture(level, wards, radius);
        if (!mist) {
            LocalLights.clear();
            current = new Atmosphere(null, wards, radius, shadows, List.of(), 0, 0, 0, true, RoomMist.OUTSIDE);
            return;
        }
        var terrain = RoofMap.capture(level, pos, last == null ? null : last.terrain, ++refresh % 8 == 0);
        var eye = client.gameRenderer.mainCamera().position();
        var room = RoomMist.tick(level, eye, last == null ? null : last.room());
        var lights = LocalLights.capture(level, eye);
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
        current = new Atmosphere(terrain, wards, radius, shadows, lights, forest, coast, flash, survey, room);
    }
}
