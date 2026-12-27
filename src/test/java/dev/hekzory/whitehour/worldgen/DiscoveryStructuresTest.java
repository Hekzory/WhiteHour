package dev.hekzory.whitehour.worldgen;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.hekzory.whitehour.worldgen.DiscoveryStructures.Columns;
import dev.hekzory.whitehour.worldgen.DiscoveryStructures.Site;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DiscoveryStructuresTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static NoiseColumn column(int... blocks) {
        var column = new NoiseColumn(-64, 384);
        for (int y : blocks) column.setSolid(y);
        return column;
    }

    @Test void surfaceSitesRespectElevationAndBuildHeight() {
        var random = RandomSource.create(42);
        Columns low = (x, z) -> column(62);
        Columns high = (x, z) -> column(101);
        assertTrue(Site.MARKS.locate(low, random).isPresent());
        assertTrue(Site.MARKS.locate(high, random).isEmpty());
        assertTrue(Site.OUTPOST.locate(low, random).isEmpty());
        assertTrue(Site.OUTPOST.locate(high, random).isEmpty());
        assertTrue(Site.MOSAIC.locate(low, random).isEmpty());
        assertTrue(Site.MOSAIC.locate(high, random).isPresent());
        assertTrue(Site.MOSAIC.locate((x, z) -> column(316), random).isEmpty());
    }

    @Test void sitesAvoidFloodedEdgesAndSteepHills() {
        var random = RandomSource.create(42);
        var wet = column(70);
        wet.setFluid(71, Blocks.WATER.defaultBlockState());
        assertTrue(Site.MARKS.locate((x, z) -> x == 0 && z == -4 ? wet : column(70), random).isEmpty());
        Columns slope = (x, z) -> column(x == 4 && z == 4 ? 84 : 80);
        assertTrue(Site.OUTPOST.locate(slope, random).isEmpty());
        var mosaic = Site.MOSAIC.locate(slope, random).orElseThrow();
        assertEquals(82, mosaic.floor());
        assertEquals(mosaic, Site.MOSAIC.locate(slope, RandomSource.create(42)).orElseThrow());
    }

    @Test void nicheFacesOutOfASolidCaveWallAndNeedsAnOpenEntrance() {
        var random = RandomSource.create(42);
        var ground = column(-30);
        var wall = column(-28, -26);
        Columns cave = (x, z) -> x == 4 && z == 0 ? wall : ground;
        var niche = Site.NICHE.locate(cave, random).orElseThrow();
        assertEquals(-30, niche.floor());
        assertEquals(Direction.WEST, niche.rotation().rotate(Direction.SOUTH));
        assertTrue(Site.NICHE.locate((x, z) -> ground, random).isEmpty());
        assertTrue(Site.NICHE.locate((x, z) -> x == -1 ? column(-29) : cave.at(x, z), random).isEmpty());
        ground.setSolid(-25);
        assertTrue(Site.NICHE.locate(cave, random).isEmpty());
    }

    @Test void villageShuffleAddsOneLocalCandidateUntilTheFirstPlacement() {
        var random = RandomSource.create(42);
        List<StructurePoolElement> vanilla = List.of(EmptyPoolElement.INSTANCE);
        for (String biome : List.of("plains", "desert", "taiga", "savanna", "snowy")) {
            var pool = Identifier.withDefaultNamespace("village/" + biome + "/houses");
            var candidates = VillageWorkshops.candidates(pool, vanilla, List.of(), random);
            assertEquals(2, candidates.size());
            assertTrue(candidates.contains(EmptyPoolElement.INSTANCE));
            var workshop = (SinglePoolElement) candidates.stream().filter(e -> e != EmptyPoolElement.INSTANCE)
                    .findFirst().orElseThrow();
            assertEquals("whitehour:workshop/" + biome, workshop.getTemplateLocation().toString());
            var placed = new PoolElementStructurePiece(null, workshop, BlockPos.ZERO, 1, Rotation.NONE,
                    new BoundingBox(BlockPos.ZERO), LiquidSettings.IGNORE_WATERLOGGING);
            assertSame(vanilla, VillageWorkshops.candidates(pool, vanilla, List.of(placed), random));
        }
        for (String id : List.of("minecraft:village/plains/zombie/houses", "minecraft:village/plains/streets",
                "other:village/plains/houses")) {
            assertSame(vanilla, VillageWorkshops.candidates(Identifier.parse(id), vanilla, List.of(), random));
        }
    }

    @Test void eachStructureSetLeadsToExactlyOneInscription() throws IOException {
        for (var site : Site.values()) {
            String name = site.getSerializedName();
            var entries = worldgen("structure_set/" + name).getAsJsonArray("structures");
            assertEquals(1, entries.size());
            assertEquals("whitehour:" + name, entries.get(0).getAsJsonObject().get("structure").getAsString());
            var structure = worldgen("structure/" + name);
            assertEquals("whitehour:discovery", structure.get("type").getAsString());
            assertEquals(name, structure.get("site").getAsString());
            assertInscription(name, switch (site) {
                case OUTPOST, NICHE -> "lantern";
                case MARKS -> "gauge";
                case MOSAIC -> "clock";
            });
        }
        for (String biome : List.of("plains", "desert", "taiga", "savanna", "snowy")) {
            assertInscription("workshop/" + biome, "lantern");
        }
    }

    private static JsonObject worldgen(String path) throws IOException {
        try (var stream = DiscoveryStructuresTest.class.getResourceAsStream("/data/whitehour/worldgen/" + path + ".json")) {
            assertNotNull(stream, path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void assertInscription(String name, String recipe) throws IOException {
        try (var stream = DiscoveryStructuresTest.class.getResourceAsStream("/data/whitehour/structure/" + name + ".nbt")) {
            assertNotNull(stream, name);
            var nbt = NbtIo.readCompressed(stream, NbtAccounter.unlimitedHeap());
            var palette = nbt.getListOrEmpty("palette");
            var inscriptions = nbt.getListOrEmpty("blocks").compoundStream()
                    .map(block -> palette.getCompoundOrEmpty(block.getInt("state").orElseThrow()).getStringOr("id", ""))
                    .filter(id -> id.endsWith("_inscription")).toList();
            assertEquals(List.of("whitehour:" + recipe + "_inscription"), inscriptions, name);
        }
    }
}
