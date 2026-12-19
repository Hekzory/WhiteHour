package dev.hekzory.whitehour.render;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Interior faces of nearby windows with cold outdoor air on the other side. */
record ColdPane(Vec3 face, boolean acrossX) {
    static final int LIMIT = 12;

    static List<ColdPane> capture(ClientLevel level, Vec3 eye, List<BlockPos> candidates) {
        if (!ClientFog.sheltered() || candidates.isEmpty()) return List.of();
        var result = new ArrayList<ColdPane>();
        for (var pos : candidates) {
            if (pos.distToCenterSqr(eye) > 49 || pos.getY() >= ClientFog.ceiling()
                    || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            var state = level.getBlockState(pos);
            if (!LocalLights.glass(state) || !state.getFluidState().isEmpty()) continue;
            boolean pane = state.is(Blocks.GLASS_PANE) || state.getBlock() instanceof StainedGlassPaneBlock;
            var center = Vec3.atCenterOf(pos);
            for (var out : Direction.Plane.HORIZONTAL) {
                boolean acrossX = out.getStepX() == 0;
                // Skip unconnected ends and corners rather than drawing a film across a gap.
                if (pane && (state.getValue(BlockStateProperties.WEST) != acrossX
                        || state.getValue(BlockStateProperties.EAST) != acrossX
                        || state.getValue(BlockStateProperties.NORTH) == acrossX
                        || state.getValue(BlockStateProperties.SOUTH) == acrossX)) continue;
                Vec3 face = center.relative(out, pane ? -0.0625 : -0.5);
                if ((eye.x - face.x) * out.getStepX() + (eye.z - face.z) * out.getStepZ() >= 0) continue;
                var outer = pos.relative(out);
                if (!level.hasChunk(outer.getX() >> 4, outer.getZ() >> 4)
                        || level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        outer.getX(), outer.getZ()) > outer.getY() || !level.getBlockState(outer).isAir()) continue;
                if (WardSystem.reaches(level, pos, eye)) result.add(new ColdPane(face, acrossX));
                break;
            }
            if (result.size() == LIMIT) break;
        }
        return List.copyOf(result);
    }
}
