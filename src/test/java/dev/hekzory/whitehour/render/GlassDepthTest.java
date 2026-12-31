package dev.hekzory.whitehour.render;

import java.util.Arrays;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GlassDepthTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void allDyesKeepTheirIdsAndWaterloggedPanesStopTheRay() {
        for (var dye : DyeColor.VALUES) {
            var glass = Blocks.STAINED_GLASS.pick(dye).defaultBlockState();
            var pane = Blocks.STAINED_GLASS_PANE.pick(dye).defaultBlockState();
            assertEquals(2 + dye.getId(), GlassDepth.encode(glass));
            assertEquals(18 + dye.getId(), GlassDepth.encode(pane));
            assertEquals(1, GlassDepth.encode(pane.setValue(BlockStateProperties.WATERLOGGED, true)));
        }
        for (var block : List.of(Blocks.AIR, Blocks.GLASS, Blocks.GLASS_PANE, Blocks.LANTERN, Blocks.POPPY)) {
            assertEquals(0, GlassDepth.encode(block.defaultBlockState()), block::toString);
        }
        for (var block : List.of(Blocks.STONE, Blocks.OAK_LOG, Blocks.OAK_PLANKS, Blocks.OAK_LEAVES,
                Blocks.TINTED_GLASS, Blocks.WATER, Blocks.OAK_DOOR)) {
            assertEquals(1, GlassDepth.encode(block.defaultBlockState()), block::toString);
        }
        assertEquals(0, GlassDepth.encode(Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.OPEN, true)));
    }

    private static LevelChunkSection section(Block fill) {
        var states = new PalettedContainer<>(fill.defaultBlockState(),
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        return new LevelChunkSection(states, null);
    }

    private static int cell(GlassDepth map, int x, int y, int z) {
        return map.cells()[(x + 64 * (z + 64 * (y / 4))) * 4 + y % 4];
    }

    @Test void sectionsPackAcrossBothLayersAndMissingChunksStopTheRay() {
        var sections = new LevelChunkSection[32];
        Arrays.fill(sections, section(Blocks.AIR));
        sections[0] = section(Blocks.STONE);
        sections[1] = null;
        sections[6] = section(Blocks.AIR);
        sections[31] = section(Blocks.AIR);
        assertNull(GlassDepth.pack(-64, 48, 0, sections, null));
        sections[6].setBlockState(3, 14, 8, Blocks.STAINED_GLASS.orange().defaultBlockState());
        sections[31].setBlockState(15, 15, 15, Blocks.STAINED_GLASS_PANE.black().defaultBlockState());
        var map = GlassDepth.pack(-64, 48, 0, sections, null);
        assertNotNull(map);
        assertEquals(64 * 512 * 4, map.cells().length);
        assertEquals(1, cell(map, 15, 15, 15));
        assertEquals(1, cell(map, 16, 0, 0));
        assertEquals(0, cell(map, 0, 16, 0));
        assertEquals(3, cell(map, 35, 14, 24));
        assertEquals(0, cell(map, 35, 15, 24));
        assertEquals(33, cell(map, 63, 31, 63));
    }

    @Test void reuseUnchangedSnapshotsAndForgetTheLastBrokenWindow() {
        var sections = new LevelChunkSection[32];
        Arrays.fill(sections, section(Blocks.AIR));
        sections[0] = section(Blocks.AIR);
        sections[0].setBlockState(5, 6, 8, Blocks.STAINED_GLASS.red().defaultBlockState());
        var first = GlassDepth.pack(0, 0, 0, sections, null);
        assertSame(first, GlassDepth.pack(0, 0, 0, sections, first));
        assertSame(first.cells(), GlassDepth.pack(16, 0, 0, sections, first).cells());
        sections[0].setBlockState(5, 6, 9, Blocks.OAK_LOG.defaultBlockState());
        var next = GlassDepth.pack(0, 0, 0, sections, first);
        assertNotSame(first.cells(), next.cells());
        assertEquals(0, cell(first, 5, 6, 9));
        assertEquals(1, cell(next, 5, 6, 9));
        sections[0].setBlockState(5, 6, 8, Blocks.AIR.defaultBlockState());
        assertNull(GlassDepth.pack(0, 0, 0, sections, next));
        assertEquals(16, cell(next, 5, 6, 8));
    }
}
