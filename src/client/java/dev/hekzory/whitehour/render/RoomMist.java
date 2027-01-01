package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.function.Function;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Visual response only. Gameplay protection always follows the latest server snapshot. */
public record RoomMist(BlockPos opening, float plume, float fill, float angle, float draft, float floorDrop,
                       boolean trackedDoor, Vec3 firstEdgeEye) {
    static final RoomMist OUTSIDE = new RoomMist(null, 0, 1, 0, 0, 0, false, null);
    private static final RoomMist SEALED = new RoomMist(null, 0, 0, 0, 0, 0, false, null);

    RoomMist sample(RoomMist previous, float tick) {
        // Never move a plume across the room or carry outdoor fog into a
        // newly sealed house. A fresh gust starts at age zero (draft = 1).
        if (opening == null || previous == null || previous == OUTSIDE) return this;
        boolean same = opening.equals(previous.opening);
        if (!same && fill < previous.fill) return this;
        float start = same && previous.draft >= draft ? previous.draft : draft;
        return new RoomMist(opening, Mth.lerp(tick, same ? previous.plume : 0, plume),
                Mth.lerp(tick, previous.fill, fill), angle, Mth.lerp(tick, start, draft), floorDrop,
                trackedDoor, firstEdgeEye);
    }

    record Inlet(BlockPos at, boolean door, Direction normal, boolean visible, float drop) {
        double side(Vec3 pos) {
            return (pos.x - at.getX() - 0.5) * normal.getStepX()
                    + (pos.z - at.getZ() - 0.5) * normal.getStepZ();
        }
    }

    static RoomMist tick(ClientLevel level, Vec3 eye, RoomMist previous) {
        boolean sheltered = ClientFog.sheltered();
        var source = inlet(level, eye, ClientFog.opening());
        // A long porch can put the far side of the room outside the server's
        // air search. Keep a visible wisp at the last confirmed threshold only.
        if (source == null && sheltered && previous != null && previous.trackedDoor
                && previous.opening.distToCenterSqr(eye) < 26 * 26) {
            var door = inlet(level, eye, previous.opening);
            if (retain(door, eye, pos -> cell(level, pos))) {
                return advance(previous, eye, true, door, true);
            }
        }
        return advance(previous, eye, sheltered, source);
    }

    // A second closed door may have cut off the flow from outside. Require
    // a clear path under the eaves before retaining a previously seen door.
    static boolean retain(Inlet door, Vec3 eye, Function<BlockPos, InletGeometry.Cell> sample) {
        if (door == null || !door.door || !door.visible || door.normal == null || door.side(eye) < 0) return false;
        for (int i = 1; i <= 6; i++) {
            var cell = sample.apply(door.at.relative(door.normal.getOpposite(), i));
            if (cell == InletGeometry.Cell.OUTDOORS) return true;
            if (cell != InletGeometry.Cell.COVERED) return false;
        }
        return false;
    }

    private static Inlet inlet(ClientLevel level, Vec3 eye, BlockPos opening) {
        if (opening == null) return null;
        var section = level.getChunkSource().getChunkNow(opening.getX() >> 4, opening.getZ() >> 4);
        if (section == null) return new Inlet(opening, false, null, false, 0);
        var state = section.getBlockState(opening);
        boolean door = state.hasProperty(BlockStateProperties.OPEN);
        boolean open = state.getValueOrElse(BlockStateProperties.OPEN, false);
        // The server can return either half of the same doorway.
        BlockPos at = door && state.getValueOrElse(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)
                == DoubleBlockHalf.UPPER ? opening.below() : opening;
        Direction normal = inward(level, at, state);
        boolean visible = normal != null && (!door || open) && (WardSystem.reaches(level, at, eye)
                || (state.is(BlockTags.DOORS) && WardSystem.reaches(level, at.above(), eye)));
        float drop = normal == null ? 0 : InletGeometry.floorDrop(at, normal, pos -> {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockState(pos).getCollisionShape(chunk, pos);
        });
        return new Inlet(at, open, normal, visible, drop);
    }

    static RoomMist advance(RoomMist previous, Vec3 eye, boolean sheltered, Inlet inlet) {
        return advance(previous, eye, sheltered, inlet, false);
    }

    static RoomMist advance(RoomMist previous, Vec3 eye, boolean sheltered, Inlet inlet, boolean distant) {
        if (inlet == null && !sheltered) return OUTSIDE;
        boolean nearby = previous != null && previous.opening != null && previous.opening.distToCenterSqr(eye) < 26 * 26;
        if (inlet == null && !nearby) return SEALED;
        // The search also returns the edge of a porch. Keep that air outside
        // until we reach a doorway or the server confirms shelter.
        boolean entering = previous == null || previous == OUTSIDE || (previous.opening != null && !nearby);
        BlockPos at = inlet == null ? previous.opening : inlet.at;
        boolean same = nearby && previous.opening.equals(at);
        if (!sheltered && !inlet.door && (entering || (!same && previous.beyondThreshold(eye)))) return OUTSIDE;
        // The covered edge may first appear after a teleport from indoors.
        // Distinguish crossing the door from an actual breach in this room.
        if (!entering && !same && inlet != null && inlet.door && inlet.normal != null && previous.firstEdgeEye != null
                && inlet.side(previous.firstEdgeEye) < -0.5 && inlet.side(eye) >= -0.5) entering = true;
        float fill = entering ? 0 : previous.fill;
        // Door grace protects the player while the air slowly thickens.
        // The server can still trace a doorway hidden behind furniture.
        if (!sheltered) fill = Math.min(1, fill + 1f / 60);
        else if (inlet != null && inlet.door && !distant) fill = Math.min(1, fill + 1f / 120);
        else fill = Math.max(0, fill - 1f / 80);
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
        if (fill == 0 && plume == 0) return SEALED;
        Vec3 edge = inlet != null && !inlet.door && inlet.normal == null
                ? (same && previous.firstEdgeEye != null ? previous.firstEdgeEye : eye) : null;
        return new RoomMist(at, plume, fill, angle, draft, drop, inlet != null && inlet.door, edge);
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
                state.getValueOrElse(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), pos -> cell(level, pos));
    }

    private static InletGeometry.Cell cell(ClientLevel level, BlockPos pos) {
        int x = pos.getX(), z = pos.getZ();
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return InletGeometry.Cell.UNKNOWN;
        if (chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) < pos.getY()) {
            return InletGeometry.Cell.OUTDOORS;
        }
        return chunk.getBlockState(pos).isAir() ? InletGeometry.Cell.COVERED : InletGeometry.Cell.WALL;
    }
}
