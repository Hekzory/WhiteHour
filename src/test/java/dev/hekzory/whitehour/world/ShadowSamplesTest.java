package dev.hekzory.whitehour.world;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShadowSamplesTest {
    private final BlockPos lamp = new BlockPos(-17, -3, 31);
    private final Vec3 center = Vec3.atCenterOf(lamp);
    private final ShadowSamples samples = new ShadowSamples(lamp, 40);
    private final Map<BlockPos, VoxelShape> world = new HashMap<>();

    private VoxelShape barrier(BlockPos pos) {
        return world.getOrDefault(pos, Shapes.empty());
    }

    @Test
    void recheckTheFirstHitAndTraceNewlyExposedTerrain() {
        world.put(lamp.east(3), null);
        assertEquals(2.5, samples.refresh(this::barrier).applyAsDouble(center.add(40, 0, 0)));
        world.put(lamp.east(15), null);
        assertNull(samples.refresh(this::barrier));
        world.remove(lamp.east(3));
        assertEquals(14.5, samples.refresh(this::barrier).applyAsDouble(center.add(40, 0, 0)));
        world.put(lamp.east(2), Shapes.box(0, 0, 0, 1, 0.25, 1));
        assertEquals(14.5, samples.refresh(this::barrier).applyAsDouble(center.add(40, 0, 0)));
        world.put(lamp.east(2), Shapes.box(0, 0, 0, 1, 0.75, 1));
        assertEquals(1.5, samples.refresh(this::barrier).applyAsDouble(center.add(40, 0, 0)));
    }

    @Test
    void overlappingRaysCheckEachCellOnceAndBothExtremesInvalidate() {
        var trace = samples.refresh(this::barrier);
        assertEquals(Double.POSITIVE_INFINITY, trace.applyAsDouble(center.add(-40, 0, 0)));
        assertEquals(Double.POSITIVE_INFINITY, trace.applyAsDouble(center.add(40, 0, 0)));
        trace.applyAsDouble(center.add(40, 0, 0));
        int[] checks = {0};
        assertNull(samples.refresh(pos -> {
            checks[0]++;
            return barrier(pos);
        }));
        assertEquals(80, checks[0]);
        world.put(lamp.west(40), null);
        trace = samples.refresh(this::barrier);
        assertEquals(39.5, trace.applyAsDouble(center.add(-40, 0, 0)));
        trace.applyAsDouble(center.add(40, 0, 0));
        world.put(lamp.east(40), null);
        assertEquals(39.5, samples.refresh(this::barrier).applyAsDouble(center.add(40, 0, 0)));
    }
}
