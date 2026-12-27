package dev.hekzory.whitehour.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.hekzory.whitehour.WhiteHour;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;

public final class DiscoveryStructures extends Structure {
    private static final MapCodec<DiscoveryStructures> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            settingsCodec(instance),
            StringRepresentable.fromEnum(Site::values).fieldOf("site").forGetter(s -> s.site)
    ).apply(instance, DiscoveryStructures::new));
    private static final StructureType<DiscoveryStructures> TYPE = () -> CODEC;

    private final Site site;
    private final StructurePoolElement element;

    public static void init() {
        Registry.register(BuiltInRegistries.STRUCTURE_TYPE, Identifier.fromNamespaceAndPath(WhiteHour.ID, "discovery"), TYPE);
    }

    private DiscoveryStructures(StructureSettings settings, Site site) {
        super(settings);
        this.site = site;
        element = StructurePoolElement.single(WhiteHour.ID + ":" + site.id).apply(StructureTemplatePool.Projection.RIGID);
    }

    @Override public StructureType<?> type() {
        return TYPE;
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        int x = context.chunkPos().getMiddleBlockX();
        int z = context.chunkPos().getMiddleBlockZ();
        Columns terrain = (dx, dz) -> context.chunkGenerator().getBaseColumn(
                x + dx, z + dz, context.heightAccessor(), context.randomState());
        return site.locate(terrain, context.random()).map(location -> {
            var anchor = new BlockPos(x, location.floor, z);
            var corner = anchor.subtract(site.pivot().rotate(location.rotation));
            return new GenerationStub(anchor, pieces -> {
                var manager = context.structureTemplateManager();
                var box = element.getBoundingBox(manager, corner, location.rotation);
                pieces.addPiece(new PoolElementStructurePiece(manager, element, corner, 1, location.rotation,
                        box, LiquidSettings.IGNORE_WATERLOGGING));
            });
        });
    }

    @FunctionalInterface
    interface Columns {
        NoiseColumn at(int dx, int dz);
    }

    record Location(int floor, Rotation rotation) {}

    enum Site implements StringRepresentable {
        OUTPOST("outpost", 63, 100),
        NICHE("niche", -50, -8),
        MARKS("marks", 62, 72),
        MOSAIC("mosaic", 76, Integer.MAX_VALUE);

        final String id;
        final int minY, maxY;

        Site(String id, int minY, int maxY) {
            this.id = id;
            this.minY = minY;
            this.maxY = maxY;
        }

        @Override public String getSerializedName() {
            return id;
        }

        // Surface templates pivot on the centre tile, the niche on its entrance.
        BlockPos pivot() {
            return new BlockPos(this == NICHE ? 3 : 4, 1, 4);
        }

        Optional<Location> locate(Columns terrain, RandomSource random) {
            NoiseColumn center = terrain.at(0, 0);
            if (this == NICHE) return inCave(terrain, center, random);
            int ground = center.findTopSolidBlockY();
            if (ground < minY || ground > maxY || center.topBlockY() != ground) return Optional.empty();

            int low = ground, high = ground;
            for (int dx = -4; dx <= 4; dx += 4) {
                for (int dz = -4; dz <= 4; dz += 4) {
                    if (dx == 0 && dz == 0) continue;
                    NoiseColumn column = terrain.at(dx, dz);
                    int y = column.findTopSolidBlockY();
                    if (column.topBlockY() != y) return Optional.empty();
                    low = Math.min(low, y);
                    high = Math.max(high, y);
                    if (high - low > (this == MOSAIC ? 4 : 2)) return Optional.empty();
                }
            }

            // One course of buried foundation. Keep the lowest edge in contact with the ground.
            int floor = (low + high) / 2;
            if (floor < minY || floor > maxY || floor - 1 < center.minBlockY()
                    || floor + 7 > center.maxBlockY()) return Optional.empty();
            return Optional.of(new Location(floor, Rotation.getRandom(random)));
        }

        private Optional<Location> inCave(Columns terrain, NoiseColumn center, RandomSource random) {
            int bottom = Math.max(minY, center.minBlockY() + 1);
            for (int y = Math.min(maxY, center.maxBlockY() - 5); y >= bottom; y--) {
                if (!center.isSolid(y) || !center.isEmpty(y + 1) || !center.isEmpty(y + 2)
                        || !center.isEmpty(y + 3) || !center.isEmpty(y + 4) || !center.isEmpty(y + 5)) continue;
                for (var rotation : Rotation.getShuffled(random)) {
                    Direction back = rotation.rotate(Direction.NORTH);
                    int dx = back.getStepX(), dz = back.getStepZ();
                    NoiseColumn wall = terrain.at(4 * dx, 4 * dz);
                    if (!wall.isSolid(y + 2) || !wall.isSolid(y + 4)) continue;
                    NoiseColumn entrance = terrain.at(-dx, -dz);
                    if (entrance.isEmpty(y + 1) && entrance.isEmpty(y + 2)) {
                        return Optional.of(new Location(y, rotation));
                    }
                }
            }
            return Optional.empty();
        }
    }
}
