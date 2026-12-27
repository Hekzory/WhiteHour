package dev.hekzory.whitehour.knowledge;

import java.util.Map;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;

final class DiscoveryLoot {
    record Source(Discovery find, float chance) {}

    static final Map<ResourceKey<LootTable>, Source> CONTAINERS = Map.of(
            BuiltInLootTables.VILLAGE_WEAPONSMITH, new Source(Discovery.LANTERN, 0.30F),
            BuiltInLootTables.VILLAGE_TOOLSMITH, new Source(Discovery.LANTERN, 0.35F),
            BuiltInLootTables.ABANDONED_MINESHAFT, new Source(Discovery.LANTERN, 0.04F),
            BuiltInLootTables.ABANDONED_CAMP_COMMON_CHEST, new Source(Discovery.GAUGE, 0.35F),
            BuiltInLootTables.VILLAGE_FISHER, new Source(Discovery.GAUGE, 0.50F),
            BuiltInLootTables.IGLOO_CHEST, new Source(Discovery.GAUGE, 0.45F),
            BuiltInLootTables.SHIPWRECK_MAP, new Source(Discovery.CLOCK, 0.18F),
            BuiltInLootTables.VILLAGE_CARTOGRAPHER, new Source(Discovery.CLOCK, 0.40F),
            BuiltInLootTables.PILLAGER_OUTPOST, new Source(Discovery.CLOCK, 0.25F));

    static final Map<ResourceKey<LootTable>, Discovery> DIGS = Map.of(
            BuiltInLootTables.TRAIL_RUINS_ARCHAEOLOGY_COMMON, Discovery.LANTERN,
            BuiltInLootTables.DESERT_WELL_ARCHAEOLOGY, Discovery.GAUGE,
            BuiltInLootTables.OCEAN_RUIN_WARM_ARCHAEOLOGY, Discovery.CLOCK,
            BuiltInLootTables.OCEAN_RUIN_COLD_ARCHAEOLOGY, Discovery.CLOCK);

    private DiscoveryLoot() {}

    static void init() {
        LootTableEvents.MODIFY.register((key, table, source, registries) -> {
            if (!source.isBuiltin()) return;
            var chest = CONTAINERS.get(key);
            if (chest != null) {
                table.withPool(LootPool.lootPool().when(LootItemRandomChanceCondition.randomChance(chest.chance))
                        .add(LootItem.lootTableItem(chest.find.drawing())));
            }
            // Brushable blocks hold just one result. Replace only common materials, never rare loot.
            var dig = DIGS.get(key);
            if (dig != null) {
                table.apply(registries.getOrThrow(ResourceKey.create(Registries.ITEM_MODIFIER,
                        Discovery.id(dig.nameKey() + "_tablet"))));
            }
        });
    }
}
