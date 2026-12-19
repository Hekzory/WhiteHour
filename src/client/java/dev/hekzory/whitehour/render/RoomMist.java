package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.WardSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Visual response only. Gameplay protection always follows the latest server snapshot. */
public record RoomMist(BlockPos opening, float plume, float fill, float angle, float draft, float floorDrop) {
    static final RoomMist OUTSIDE = new RoomMist(null, 0, 1, 0, 0, 0);
    private static final RoomMist SEALED = new RoomMist(null, 0, 0, 0, 0, 0);

    RoomMist sample(RoomMist previous, float tick) {
        // Never move a plume across the room or carry outdoor fog into a
        // newly sealed house. A fresh gust starts at age zero (draft = 1).
        if (opening == null || previous == null) return this;
        boolean same = opening.equals(previous.opening);
        float start = same && previous.draft >= draft ? previous.draft : draft;
        return new RoomMist(opening, Mth.lerp(tick, same ? previous.plume : 0, plume),
                Mth.lerp(tick, previous.fill, fill), angle, Mth.lerp(tick, start, draft), floorDrop);
    }

    static RoomMist tick(ClientLevel level, Vec3 eye, RoomMist previous) {
        BlockPos at = threshold(level, ClientFog.opening());
        boolean sheltered = ClientFog.sheltered();
        if (at == null && !sheltered) return OUTSIDE;
        boolean nearby = previous != null && previous.opening != null && previous.opening.distToCenterSqr(eye) < 26 * 26;
        // Only a previously observed opening leaves mist behind. Entering a
        // sealed shelter must not carry the full outdoor density into the room.
        if (at == null) {
            if (!nearby) return SEALED;
            at = previous.opening;
        }
        boolean same = nearby && previous.opening.equals(at);
        float fill = previous == null ? (sheltered ? 0 : 1) : previous.fill;
        // A door lets in wisps during grace. A breach starts filling the room
        // immediately, then closing the last exit lets the air settle again.
        fill = sheltered ? Math.max(0, fill - 1f / 80) : Math.min(1, fill + 1f / 60);
        float plume = same ? previous.plume : 0;
        float angle = same ? previous.angle : 0;
        float drop = same ? previous.floorDrop : 0;
        Direction normal = ClientFog.opening() == null ? null : inward(level, at);
        if (normal != null) {
            angle = (float) Math.atan2(normal.getStepZ(), normal.getStepX());
            drop = InletGeometry.floorDrop(at, normal, pos -> {
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                return chunk == null ? null : chunk.getBlockState(pos).getCollisionShape(chunk, pos);
            });
        }
        boolean visible = normal != null && WardSystem.reaches(level, at, eye);
        plume = visible ? Math.min(1, plume + 1f / 27) : Math.max(0, plume - 1f / 55);
        // One small floor-level swirl when a previously closed room admits
        // air. Walking in from outdoors or turning to face the door can't retrigger it.
        float draft = same ? Math.max(0, previous.draft - 1f / 36) : 0;
        if (!same && visible && sheltered && previous != null && previous.fill == 0
                && previous.opening == null) draft = 1;
        return new RoomMist(fill == 0 && plume == 0 ? null : at, plume, fill, angle, draft, drop);
    }

    public static boolean isOpening(ClientLevel level, BlockPos at) {
        return inward(level, at) != null;
    }

    // The server may find either half of the same door from different floors.
    private static BlockPos threshold(ClientLevel level, BlockPos at) {
        if (at == null || !level.hasChunk(at.getX() >> 4, at.getZ() >> 4)) return at;
        var state = level.getBlockState(at);
        return state.hasProperty(BlockStateProperties.OPEN)
                && state.getValueOrElse(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)
                == DoubleBlockHalf.UPPER ? at.below() : at;
    }

    private static Direction inward(ClientLevel level, BlockPos at) {
        if (at == null || !level.hasChunk(at.getX() >> 4, at.getZ() >> 4)) return null;
        var state = level.getBlockState(at);
        return InletGeometry.inward(at, state.hasProperty(BlockStateProperties.OPEN),
                state.getValueOrElse(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), pos -> {
                    int x = pos.getX(), z = pos.getZ();
                    var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                    if (chunk == null) return InletGeometry.Cell.UNKNOWN;
                    if (chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) < pos.getY()) {
                        return InletGeometry.Cell.OUTDOORS;
                    }
                    return chunk.getBlockState(pos).isAir() ? InletGeometry.Cell.COVERED : InletGeometry.Cell.WALL;
                });
    }
}
