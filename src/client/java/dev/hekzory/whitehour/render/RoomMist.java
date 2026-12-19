package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.WardSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Visual response only. Gameplay protection always follows the latest server snapshot. */
public record RoomMist(BlockPos opening, float plume, float fill, float angle, float draft) {
    static final RoomMist OUTSIDE = new RoomMist(null, 0, 1, 0, 0);
    private static final RoomMist SEALED = new RoomMist(null, 0, 0, 0, 0);

    static RoomMist tick(ClientLevel level, Vec3 eye, RoomMist previous) {
        BlockPos at = ClientFog.opening();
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
        float angle = same ? previous.angle : inward(level, eye, at);
        boolean visible = at != null && Float.isFinite(angle) && WardSystem.reaches(level, at, eye);
        plume = visible && ClientFog.opening() != null
                ? Math.min(1, plume + 1f / 27) : Math.max(0, plume - 1f / 55);
        // One small floor-level swirl when a previously closed room admits
        // air. Walking in from outdoors or turning to face the door can't retrigger it.
        float draft = same ? Math.max(0, previous.draft - 1f / 36) : 0;
        if (!same && visible && sheltered && previous != null && previous.fill == 0
                && previous.opening == null && ClientFog.opening() != null) draft = 1;
        return new RoomMist(fill == 0 && plume == 0 ? null : at, plume, fill, angle, draft);
    }

    public static boolean isOpening(ClientLevel level, Vec3 eye, BlockPos at) {
        return Float.isFinite(inward(level, eye, at));
    }

    // Fix the jet to the wall, so walking past a window won't rotate it.
    // The edge of a free-standing roof or bridge is not a window.
    private static float inward(ClientLevel level, Vec3 eye, BlockPos at) {
        if (at == null || !level.hasChunk(at.getX() >> 4, at.getZ() >> 4)) return Float.NaN;
        boolean door = level.getBlockState(at).hasProperty(BlockStateProperties.OPEN);
        for (var dir : Direction.Plane.HORIZONTAL) {
            BlockPos outer = at.relative(dir);
            if (!level.hasChunk(outer.getX() >> 4, outer.getZ() >> 4)
                    || level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, outer.getX(), outer.getZ()) > outer.getY()) continue;
            if (door || !level.getBlockState(at.relative(dir.getClockWise())).isAir()
                    || !level.getBlockState(at.relative(dir.getCounterClockWise())).isAir()) {
                return (float) Math.atan2(-dir.getStepZ(), -dir.getStepX());
            }
        }
        // Covered porch. The server traced the opening through the door.
        if (door) return (float) Math.atan2(eye.z - at.getZ() - 0.5, eye.x - at.getX() - 0.5);
        return Float.NaN;
    }
}
