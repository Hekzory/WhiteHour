package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.IllusionStats.Attempt;
import dev.hekzory.whitehour.illusion.IllusionStats.Outcome;
import dev.hekzory.whitehour.world.WardSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** A private light in the existing fog pass, with no block light, entity or protective field. */
record WanderingLight(LightDrift path, int began, boolean water, Attempt attempt) {
    static WanderingLight find(ClientLevel level, LocalPlayer player, RandomSource random, int now, Attempt event) {
        Vec3 ahead = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 side = ahead.cross(Vec3.Y_AXIS).scale(random.nextBoolean() ? 1 : -1);
        Vec3 eye = player.getEyePosition();
        // Let light gather on a dark window if there is one ahead.
        BlockPos focus = BlockPos.containing(eye.add(ahead.scale(12)));
        for (var pos : BlockPos.betweenClosed(focus.offset(-4, -1, -4), focus.offset(4, 2, 4))) {
            if (!IllusionSite.loaded(level, pos)) continue;
            var state = level.getBlockState(pos);
            if (!(state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE))
                    || level.getBrightness(LightLayer.BLOCK, pos) > 3) continue;
            Vec3 start = Vec3.atCenterOf(pos).subtract(ahead.scale(0.82));
            var path = new LightDrift(start, Vec3.ZERO);
            if (clear(level, eye, path, event)) return new WanderingLight(path, now, false, event);
        }
        // Drift along low ground or skim a water surface, never search beyond loaded terrain.
        for (int i = 0; i < 10; i++) {
            Vec3 point = player.position().add(ahead.scale(9 + random.nextInt(6)))
                    .add(side.scale(random.nextDouble() * 6 - 3));
            BlockPos center = BlockPos.containing(point);
            if (!IllusionSite.loaded(level, center)) continue;
            for (int dy = 1; dy >= -4; dy--) {
                BlockPos floor = center.offset(0, dy, 0);
                var state = level.getBlockState(floor);
                boolean water = state.is(Blocks.WATER);
                if (!water && !state.isFaceSturdy(level, floor, Direction.UP) && !state.is(Blocks.DIRT_PATH)) continue;
                Vec3 start = Vec3.atBottomCenterOf(floor.above()).add(0, water ? 0.46 : 0.94, 0);
                var path = new LightDrift(start, ahead.scale(1.7).add(side.scale(0.86)));
                if (clear(level, eye, path, event)) return new WanderingLight(path, now, water, event);
                break;
            }
        }
        event.reject(Outcome.TERRAIN);
        return null;
    }

    private static boolean clear(ClientLevel level, Vec3 eye, LightDrift path, Attempt event) {
        for (int age : new int[]{0, LightDrift.TICKS / 2, LightDrift.TICKS}) {
            if (!visible(level, eye, path.at(age), event)) return false;
        }
        return true;
    }

    private static boolean visible(ClientLevel level, Vec3 eye, Vec3 point, Attempt event) {
        int range = ClientFog.visibilityBlocks();
        double distance = point.distanceToSqr(eye);
        if (distance < 5 * 5 || distance >= range * range || point.y >= ClientFog.ceiling()) return false;
        if (ClientFog.nearLight(point)) {
            event.blocked();
            return false;
        }
        return WardSystem.reaches(level, point, eye);
    }

    boolean finished(int now) { return now - began >= LightDrift.TICKS; }

    Illusions.Glow sample(ClientLevel level, Vec3 eye, int now) {
        int age = now - began;
        Vec3 point = path.at(age);
        if (!visible(level, eye, point, attempt)) return null;
        float gain = LightDrift.glow(age);
        if (gain > 0) attempt.finish(Outcome.PLAYED);
        var below = BlockPos.containing(point).below();
        double surface = water && level.getBlockState(below).is(Blocks.WATER) ? below.getY() + 1.03 : Double.NaN;
        return new Illusions.Glow(point, path.at(age - 1), gain, surface);
    }
}
