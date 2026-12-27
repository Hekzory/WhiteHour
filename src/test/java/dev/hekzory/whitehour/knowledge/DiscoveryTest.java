package dev.hekzory.whitehour.knowledge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.hekzory.whitehour.ServerConfig;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DiscoveryTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void ingredientAdvancementsGiveOnlyQuietClues() throws IOException {
        for (var find : Discovery.values()) {
            var advancement = json("/data/whitehour/advancement/recipes/" + find.recipe().identifier().getPath());
            assertFalse(advancement.has("rewards"));
            var criteria = advancement.getAsJsonObject("criteria");
            assertTrue(criteria.has("ingredient"));
            assertEquals(find.recipe().identifier().toString(), criteria.getAsJsonObject("known")
                    .getAsJsonObject("conditions").get("recipes").getAsString());
            var display = advancement.getAsJsonObject("display");
            assertFalse(display.get("show_toast").getAsBoolean());
            assertFalse(display.get("announce_to_chat").getAsBoolean());
            for (var locale : List.of("en_us", "ru_ru")) {
                var lang = json("/assets/whitehour/lang/" + locale);
                for (var field : List.of("title", "description")) {
                    assertTrue(lang.has(display.getAsJsonObject(field).get("translate").getAsString()));
                }
            }
        }
    }

    @Test void threeContainerSourcesPerRecipeWithTradingOptIn() {
        assertFalse(new ServerConfig().cartographerDrawings);
        assertEquals(9, DiscoveryLoot.CONTAINERS.size());
        for (var find : Discovery.values()) {
            assertEquals(3, DiscoveryLoot.CONTAINERS.values().stream().filter(s -> s.find() == find).count());
        }
        assertEquals(0.04F, DiscoveryLoot.CONTAINERS.get(BuiltInLootTables.ABANDONED_MINESHAFT).chance());
    }

    @Test void tabletsKeepTheirEffectiveChanceWithoutDisplacingRareFinds() throws IOException {
        assertEquals(4, DiscoveryLoot.DIGS.size());
        assertFalse(DiscoveryLoot.DIGS.containsKey(BuiltInLootTables.TRAIL_RUINS_ARCHAEOLOGY_RARE));
        for (var dig : DiscoveryLoot.DIGS.entrySet()) {
            var table = json("/data/minecraft/loot_table/" + dig.getKey().identifier().getPath());
            var modifier = json("/data/whitehour/item_modifier/" + dig.getValue().nameKey() + "_tablet");
            var filter = modifier.getAsJsonObject("item_filter").getAsJsonArray("items");
            var replace = modifier.getAsJsonObject("on_pass");
            assertEquals("whitehour:" + dig.getValue().nameKey() + "_tablet", replace.get("item").getAsString());
            int total = 0, common = 0;
            for (var item : filter) {
                assertTrue(Set.of("minecraft:brick", "minecraft:clay", "minecraft:stick",
                        "minecraft:coal", "minecraft:wheat").contains(item.getAsString()));
            }
            for (var element : table.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries")) {
                var entry = element.getAsJsonObject();
                int weight = entry.has("weight") ? entry.get("weight").getAsInt() : 1;
                total += weight;
                if (filter.contains(entry.get("name"))) common += weight;
            }
            double expected = switch (dig.getValue()) {
                case LANTERN -> 0.007;
                case GAUGE -> 0.15;
                case CLOCK -> 0.01;
            };
            double rate = replace.getAsJsonObject("condition").get("chance").getAsDouble();
            assertEquals(expected, rate * common / total, 1e-8, dig.getKey().toString());
        }
    }

    private static JsonObject json(String path) throws IOException {
        var stream = DiscoveryTest.class.getResourceAsStream(path + ".json");
        assertNotNull(stream, path);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
