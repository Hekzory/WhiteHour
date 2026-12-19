package dev.hekzory.whitehour.acoustics;

import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/** Acoustic paths never confer shelter. Only the server decides when a room is protected. */
enum RoomPath {
    CLEAR, OPENING, GLASS, WALL;

    static RoomPath trace(Vec3 ear, Vec3 point, boolean outdoors, Function<BlockPos, RoomPath> barrier) {
        BlockPos source = BlockPos.containing(point);
        BlockPos listener = BlockPos.containing(ear);
        RoomPath direct = outdoors ? OPENING : CLEAR;
        return BlockGetter.traverseBlocks(ear, point, barrier, (sample, pos) -> {
            // A furnace, a chest and the floor under a footstep must not muffle themselves.
            if (pos.equals(source)) return direct;
            if (pos.equals(listener)) return null;
            RoomPath path = sample.apply(pos);
            return path == CLEAR ? null : path;
        }, ignored -> direct);
    }

    float damping(float strength, float outside) {
        return switch (this) {
            case CLEAR -> 0;
            case OPENING -> outside;
            case GLASS -> Math.max(outside, strength * 0.53f);
            case WALL -> Math.max(outside, strength * 0.77f);
        };
    }
}
