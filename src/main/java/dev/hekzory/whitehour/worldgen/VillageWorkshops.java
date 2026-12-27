package dev.hekzory.whitehour.worldgen;

import dev.hekzory.whitehour.WhiteHour;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

public final class VillageWorkshops {
    private static final Map<Identifier, StructurePoolElement> HOUSES =
            Stream.of("plains", "desert", "taiga", "savanna", "snowy").collect(Collectors.toUnmodifiableMap(
                    biome -> Identifier.withDefaultNamespace("village/" + biome + "/houses"),
                    biome -> StructurePoolElement.single(WhiteHour.ID + ":workshop/" + biome)
                            .apply(StructureTemplatePool.Projection.RIGID)));

    private VillageWorkshops() {}

    public static List<StructurePoolElement> candidates(Identifier pool, List<StructurePoolElement> shuffled,
                                                        List<?> pieces, RandomSource random) {
        var workshop = HOUSES.get(pool);
        if (workshop == null) return shuffled;
        for (Object placed : pieces) {
            if (placed instanceof PoolElementStructurePiece piece && HOUSES.containsValue(piece.getElement())) {
                return shuffled;
            }
        }
        // Inserting one candidate uniformly in the shuffle gives it weight 1. Leave the shared
        // pool, other mods' additions and the village's fallback order untouched.
        var result = new ArrayList<StructurePoolElement>(shuffled.size() + 1);
        result.addAll(shuffled);
        result.add(random.nextInt(result.size() + 1), workshop);
        return result;
    }
}
