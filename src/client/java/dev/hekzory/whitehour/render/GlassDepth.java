package dev.hekzory.whitehour.render;

import java.util.Arrays;
import java.util.IdentityHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Nearby stained windows and the first obstacles behind them for classic transparency. */
record GlassDepth(int x, int y, int z, byte[] cells) {
    static final int WIDTH = 64;
    static final int HEIGHT = WIDTH * (32 / 4);
    private static final IdentityHashMap<Block, Byte> GLASS = new IdentityHashMap<>();
    static {
        for (var dye : DyeColor.VALUES) {
            GLASS.put(Blocks.STAINED_GLASS.pick(dye), (byte) (2 + dye.getId()));
            GLASS.put(Blocks.STAINED_GLASS_PANE.pick(dye), (byte) (18 + dye.getId()));
        }
    }

    // Only the client thread samples the level. Never publish this scratch array.
    private static final byte[] sampled = new byte[WIDTH * HEIGHT * 4];
    private static ClientLevel emptyLevel;
    private static int emptyX, emptyY, emptyZ;

    static void clear() {
        emptyLevel = null;
    }

    static GlassDepth capture(ClientLevel level, BlockPos eye, GlassDepth previous, boolean refresh) {
        // Keep 24 horizontal and 8 vertical blocks of coverage even just before a shift.
        int x = ((eye.getX() + 8) & ~15) - 32;
        int y = ((eye.getY() + 8) & ~15) - 16;
        int z = ((eye.getZ() + 8) & ~15) - 32;
        if (!refresh) {
            if (previous != null && previous.x == x && previous.y == y && previous.z == z) return previous;
            if (level == emptyLevel && emptyX == x && emptyY == y && emptyZ == z) return null;
        }

        var sections = new LevelChunkSection[32];
        for (int i = 0; i < 16; i++) {
            var chunk = level.getChunkSource().getChunkNow((x >> 4) + (i & 3), (z >> 4) + (i >> 2));
            if (chunk == null) continue;
            for (int layer = 0; layer < 2; layer++) {
                int index = level.getSectionIndex(y) + layer;
                if (index >= 0 && index < level.getSectionsCount()) sections[i + layer * 16] = chunk.getSection(index);
            }
        }
        var result = pack(x, y, z, sections, previous);
        emptyLevel = result == null ? level : null;
        emptyX = x;
        emptyY = y;
        emptyZ = z;
        return result;
    }

    private static boolean hasWindow(LevelChunkSection[] sections) {
        for (var section : sections) {
            if (section == null || section.hasOnlyAir() || !section.maybeHas(GlassDepth::stained)) continue;
            // A palette can still mention a broken window. Check just this
            // section before collecting any of the surrounding obstacles.
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (stained(section.getBlockState(x, y, z))) return true;
                    }
                }
            }
        }
        return false;
    }

    static GlassDepth pack(int x, int y, int z, LevelChunkSection[] sections, GlassDepth previous) {
        if (!hasWindow(sections)) return null;
        Arrays.fill(sampled, (byte) 0);
        for (int i = 0; i < sections.length; i++) {
            var section = sections[i];
            if (section != null && section.hasOnlyAir()) continue;
            boolean solid = section == null || !section.maybeHas(state -> !state.isSolidRender());
            int x0 = (i & 3) * 16, z0 = (i >> 2 & 3) * 16, y0 = (i >> 4) * 16;
            // RGBA holds four consecutive Y cells. The next group starts 64 rows later.
            for (int dy = 0; dy < 16; dy += 4) {
                for (int dz = 0; dz < 16; dz++) {
                    int row = ((y0 + dy) >> 2) * WIDTH + z0 + dz;
                    int offset = (row * WIDTH + x0) * 4;
                    if (solid) {
                        Arrays.fill(sampled, offset, offset + 64, (byte) 1);
                        continue;
                    }
                    for (int dx = 0; dx < 16; dx++) {
                        for (int c = 0; c < 4; c++) {
                            sampled[offset++] = encode(section.getBlockState(dx, dy + c, dz));
                        }
                    }
                }
            }
        }
        if (previous != null && Arrays.equals(sampled, previous.cells)) {
            if (x == previous.x && y == previous.y && z == previous.z) return previous;
            return new GlassDepth(x, y, z, previous.cells);
        }
        return new GlassDepth(x, y, z, sampled.clone());
    }

    private static boolean stained(BlockState state) {
        return GLASS.containsKey(state.getBlock()) && state.getFluidState().isEmpty();
    }

    static byte encode(BlockState state) {
        if (state.isAir()) return 0;
        if (state.isSolidRender() || !state.getFluidState().isEmpty()) return 1;
        var block = state.getBlock();
        Byte window = GLASS.get(block);
        if (window != null) return window;
        if (block == Blocks.TINTED_GLASS || block instanceof LeavesBlock) return 1;
        if (state.hasProperty(BlockStateProperties.OPEN)) return (byte) (state.getValue(BlockStateProperties.OPEN) ? 0 : 1);
        return (byte) (state.canOcclude() ? 1 : 0);
    }
}
