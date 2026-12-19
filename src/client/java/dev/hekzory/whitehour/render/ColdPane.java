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
record ColdPane(Vec3 face, boolean acrossX, int width, int height) {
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
                if (WardSystem.reaches(level, pos, eye)) result.add(new ColdPane(face, acrossX, 1, 1));
                break;
            }
            if (result.size() == LIMIT) break;
        }
        // Merge complete rows first, then equal rows on top of each other.
        // Never span a missing pane, a corner or a change in glass thickness.
        merge(result, true);
        merge(result, false);
        return List.copyOf(result);
    }

    private static void merge(List<ColdPane> panes, boolean horizontal) {
        for (int i = 0; i < panes.size(); i++) {
            var a = panes.get(i);
            for (int j = i + 1; j < panes.size(); j++) {
                var b = panes.get(j);
                if (a.acrossX != b.acrossX) continue;
                Vec3 delta = b.face.subtract(a.face);
                if ((a.acrossX ? delta.z : delta.x) != 0) continue;
                double lateral = a.acrossX ? delta.x : delta.z;
                if (horizontal) {
                    if (delta.y != 0 || (lateral != a.width && lateral != -b.width)) continue;
                    a = new ColdPane(lateral > 0 ? a.face : b.face, a.acrossX, a.width + b.width, 1);
                } else {
                    if (lateral != 0 || a.width != b.width || (delta.y != a.height && delta.y != -b.height)) continue;
                    a = new ColdPane(delta.y > 0 ? a.face : b.face, a.acrossX, a.width, a.height + b.height);
                }
                panes.set(i, a);
                panes.remove(j);
                j = i; // Either end of the merged rectangle may now have a neighbour.
            }
        }
    }
}
