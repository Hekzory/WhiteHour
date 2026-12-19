package dev.hekzory.whitehour.world;

import java.util.Arrays;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** All cells reached by one lamp's shadow rays, up to and including each first hit. */
public final class ShadowSamples {
    private final BlockPos source;
    private int supportDirection;
    private final BlockPos min;
    private final int side;
    private static final byte OPEN = 1, STOP = 2, PARTIAL = 3;
    private final byte[] visited;
    private int[] offsets = new int[1024];
    private VoxelShape[] shapes = new VoxelShape[offsets.length];
    private int size;

    public ShadowSamples(BlockPos source, double distance) {
        this.source = source;
        int pad = (int) Math.ceil(distance);
        this.min = source.offset(-pad, -pad, -pad);
        side = 2 * pad + 1;
        visited = new byte[side * side * side];
    }

    /** Vertical direction of a full, opaque mount. Partial and transparent mounts keep their traced shape. */
    public int supportDirection() {
        return supportDirection;
    }

    private int supportDirection(LevelChunk chunk) {
        if (chunk == null) return 0;
        var state = chunk.getBlockState(source);
        if (!(state.getBlock() instanceof WardLanternBlock)) return 0;
        int dy = state.getValue(WardLanternBlock.HANGING) ? 1 : -1;
        return WardSystem.barrier(chunk, source.offset(0, dy, 0)) == null ? dy : 0;
    }

    /** Return a tracer for this refresh only, or null if every sampled barrier is unchanged. */
    public ToDoubleFunction<Vec3> refresh(Level level) {
        int x0 = min.getX() >> 4, z0 = min.getZ() >> 4;
        int width = ((min.getX() + side - 1) >> 4) - x0 + 1;
        int depth = ((min.getZ() + side - 1) >> 4) - z0 + 1;
        LevelChunk[] chunks = new LevelChunk[width * depth];
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                chunks[z * width + x] = level.getChunkSource().getChunkNow(x0 + x, z0 + z);
            }
        }
        // A lantern can switch mounts without changing either adjacent barrier.
        int sx = (source.getX() >> 4) - x0, sz = (source.getZ() >> 4) - z0;
        supportDirection = supportDirection(chunks[sz * width + sx]);
        // Never keep a chunk reference between ticks. Re-evaluate tags and dynamic shapes too.
        return refresh(pos -> {
            int x = (pos.getX() >> 4) - x0, z = (pos.getZ() >> 4) - z0;
            return WardSystem.barrier(chunks[z * width + x], pos);
        });
    }

    ToDoubleFunction<Vec3> refresh(Function<BlockPos, VoxelShape> barriers) {
        if (size > 0 && unchanged(barriers)) return null;
        Arrays.fill(shapes, 0, size, null);
        if (size > 0) Arrays.fill(visited, (byte) 0);
        size = 0;
        Vec3 start = Vec3.atCenterOf(source);
        Function<BlockPos, VoxelShape> record = pos -> {
            int x = pos.getX() - min.getX(), y = pos.getY() - min.getY(), z = pos.getZ() - min.getZ();
            int index = (z * side + y) * side + x;
            byte prior = visited[index];
            if (prior == OPEN) return Shapes.empty();
            if (prior == STOP) return null;
            var shape = barriers.apply(pos);
            if (prior == 0) {
                visited[index] = shape == Shapes.empty() ? OPEN : shape == null ? STOP : PARTIAL;
                if (size == offsets.length) {
                    offsets = Arrays.copyOf(offsets, size * 2);
                    shapes = Arrays.copyOf(shapes, size * 2);
                }
                // The server caps the radius at 32, so the largest cube is 81 blocks wide.
                offsets[size] = (x << 16) | (y << 8) | z;
                shapes[size++] = shape;
            }
            return shape;
        };
        return target -> {
            Vec3 hit = WardSystem.obstruction(source, start, target, record);
            return hit == null ? Double.POSITIVE_INFINITY : start.distanceTo(hit);
        };
    }

    private boolean unchanged(Function<BlockPos, VoxelShape> barriers) {
        var pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < size; i++) {
            int offset = offsets[i];
            pos.setWithOffset(min, offset >> 16, offset >> 8 & 255, offset & 255);
            if (barriers.apply(pos) != shapes[i]) return false;
        }
        return true;
    }
}
