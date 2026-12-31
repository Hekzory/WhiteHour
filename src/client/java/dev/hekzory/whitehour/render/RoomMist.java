package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.WardSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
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
        if (opening == null || previous == null || previous == OUTSIDE) return this;
        boolean same = opening.equals(previous.opening);
        float start = same && previous.draft >= draft ? previous.draft : draft;
        return new RoomMist(opening, Mth.lerp(tick, same ? previous.plume : 0, plume),
                Mth.lerp(tick, previous.fill, fill), angle, Mth.lerp(tick, start, draft), floorDrop);
    }

    record Inlet(BlockPos at, boolean door, Direction normal, boolean visible, float drop) {}

    static RoomMist tick(ClientLevel level, Vec3 eye, RoomMist previous) {
        return advance(previous, eye, ClientFog.sheltered(), inlet(level, eye, ClientFog.opening()));
    }

    private static Inlet inlet(ClientLevel level, Vec3 eye, BlockPos opening) {
        if (opening == null) return null;
        var section = level.getChunkSource().getChunkNow(opening.getX() >> 4, opening.getZ() >> 4);
        if (section == null) return new Inlet(opening, false, null, false, 0);
        var state = section.getBlockState(opening);
        boolean door = state.hasProperty(BlockStateProperties.OPEN);
        // The server can return either half of the same doorway.
        BlockPos at = door && state.getValueOrElse(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)
                == DoubleBlockHalf.UPPER ? opening.below() : opening;
        Direction normal = inward(level, at, state);
        boolean visible = normal != null && WardSystem.reaches(level, at, eye);
        float drop = normal == null ? 0 : InletGeometry.floorDrop(at, normal, pos -> {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockState(pos).getCollisionShape(chunk, pos);
        });
        return new Inlet(at, door, normal, visible, drop);
    }

    static RoomMist advance(RoomMist previous, Vec3 eye, boolean sheltered, Inlet inlet) {
        if (inlet == null && !sheltered) return OUTSIDE;
        boolean nearby = previous != null && previous.opening != null && previous.opening.distToCenterSqr(eye) < 26 * 26;
        if (inlet == null && !nearby) return SEALED;
        // The search also returns the edge of a porch. Keep that air outside
        // until we reach a doorway or the server confirms shelter.
        boolean entering = previous == null || previous == OUTSIDE || (previous.opening != null && !nearby);
        BlockPos at = inlet == null ? previous.opening : inlet.at;
        boolean same = nearby && previous.opening.equals(at);
        if (!sheltered && !inlet.door && (entering || (!same && previous.beyondThreshold(eye)))) return OUTSIDE;
        float fill = entering ? 0 : previous.fill;
        // A door lets in wisps during grace. A breach starts filling the room
        // immediately, then closing the last exit lets the air settle again.
        fill = sheltered ? Math.max(0, fill - 1f / 80) : Math.min(1, fill + 1f / 60);
        float plume = same ? previous.plume : 0;
        float angle = same ? previous.angle : 0;
        float drop = same ? previous.floorDrop : 0;
        if (inlet != null && inlet.normal != null) {
            angle = (float) Math.atan2(inlet.normal.getStepZ(), inlet.normal.getStepX());
            drop = inlet.drop;
        }
        boolean visible = inlet != null && inlet.visible;
        plume = visible ? Math.min(1, plume + 1f / 27) : Math.max(0, plume - 1f / 55);
        // One small floor-level swirl when a previously closed room admits
        // air. Walking in from outdoors or turning to face the door can't retrigger it.
        float draft = same ? Math.max(0, previous.draft - 1f / 36) : 0;
        if (!same && visible && sheltered && previous != null && previous.fill == 0
                && previous.opening == null) draft = 1;
        return fill == 0 && plume == 0 ? SEALED : new RoomMist(at, plume, fill, angle, draft, drop);
    }

    // Stepping back onto a covered porch can replace the doorway with
    // its outer edge without ever sending an unroofed snapshot.
    private boolean beyondThreshold(Vec3 eye) {
        if (opening == null || plume == 0) return false;
        return (eye.x - opening.getX() - 0.5) * Math.cos(angle)
                + (eye.z - opening.getZ() - 0.5) * Math.sin(angle) < -0.5;
    }

    public static boolean isOpening(ClientLevel level, BlockPos at) {
        return at != null && level.hasChunk(at.getX() >> 4, at.getZ() >> 4)
                && inward(level, at, level.getBlockState(at)) != null;
    }

    private static Direction inward(ClientLevel level, BlockPos at, BlockState state) {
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
