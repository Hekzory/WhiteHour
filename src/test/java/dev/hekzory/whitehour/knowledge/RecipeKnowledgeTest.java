package dev.hekzory.whitehour.knowledge;

import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.world.item.crafting.Recipe;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecipeKnowledgeTest {
    private static final ResourceKey<Recipe<?>> LANTERN = key("whitehour:ward_lantern");
    private static final ResourceKey<Recipe<?>> GAUGE = key("whitehour:gauge_post");
    private static final ResourceKey<Recipe<?>> CLOCK = key("whitehour:mist_clock");

    private static ResourceKey<Recipe<?>> key(String name) {
        return ResourceKey.create(Registries.RECIPE, Identifier.parse(name));
    }

    private static ServerRecipeBook book() {
        return new ServerRecipeBook((id, resolver) -> {});
    }

    @Test void onlyInstrumentRecipeIdsAreGated() {
        var player = book();
        for (var id : List.of(LANTERN, GAUGE, CLOCK)) assertFalse(RecipeKnowledge.canCraft(player, id));
        for (var id : List.of(key("minecraft:clock"), key("other:mist_clock"), key("whitehour:other"))) {
            assertTrue(RecipeKnowledge.canCraft(player, id));
            assertTrue(RecipeKnowledge.canAutomate(null, id));
        }
    }

    @Test void aSharedWorldDiscoveryDoesNotGrantAnyoneElsesRecipe() {
        var world = new RecipeKnowledge(List.of());
        var first = book();
        var second = book();
        assertFalse(world.discover(first));
        first.add(LANTERN);
        assertTrue(RecipeKnowledge.canCraft(first, LANTERN));
        assertTrue(world.discover(first));
        assertTrue(world.isDirty());
        assertTrue(world.discovered(LANTERN));
        assertFalse(world.discovered(GAUGE));
        assertFalse(RecipeKnowledge.canCraft(second, LANTERN));
        assertFalse(RecipeKnowledge.canCraft(first, GAUGE));

        world.setDirty(false);
        second.add(LANTERN);
        assertFalse(world.discover(second));
        assertFalse(world.isDirty());
        assertTrue(RecipeKnowledge.canCraft(second, LANTERN));
        first.remove(LANTERN);
        assertFalse(RecipeKnowledge.canCraft(first, LANTERN));
        assertTrue(world.discovered(LANTERN));
    }

    @Test void automationPersistsAcrossRestartButDoesNotLeakToAnotherWorld() {
        var player = book();
        player.add(CLOCK);
        player.add(GAUGE);
        var world = new RecipeKnowledge(List.of());
        assertTrue(world.discover(player));
        var saved = RecipeKnowledge.CODEC.encodeStart(JsonOps.INSTANCE, world).getOrThrow();
        var reloaded = RecipeKnowledge.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertFalse(reloaded.discovered(LANTERN));
        assertTrue(reloaded.discovered(GAUGE));
        assertTrue(reloaded.discovered(CLOCK));
        assertFalse(reloaded.discover(player));
        assertFalse(new RecipeKnowledge(List.of()).discovered(CLOCK));
    }

    @Test void vanillaRespawnAndRejoinPreserveKnownRecipes() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var player = book();
        player.add(CLOCK);
        var respawn = book();
        respawn.copyOverData(player);
        var reconnect = book();
        reconnect.loadUntrusted(respawn.pack(), id -> true);
        assertTrue(RecipeKnowledge.canCraft(reconnect, CLOCK));
        assertFalse(RecipeKnowledge.canCraft(reconnect, LANTERN));
        var world = new RecipeKnowledge(List.of());
        assertTrue(world.discover(reconnect));
        assertTrue(world.discovered(CLOCK));
    }
}
