package dev.hekzory.whitehour.knowledge;

import com.mojang.serialization.Codec;
import dev.hekzory.whitehour.WhiteHour;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.world.inventory.CrafterMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Players use their vanilla recipe books. Only the crafter's discoveries are shared across the save. */
public final class RecipeKnowledge extends SavedData {
    private static final List<ResourceKey<Recipe<?>>> INSTRUMENTS = Arrays.stream(Discovery.values())
            .map(Discovery::recipe).toList();

    static final Codec<RecipeKnowledge> CODEC = ResourceKey.codec(Registries.RECIPE).listOf()
            .fieldOf("recipes").xmap(RecipeKnowledge::new, data -> List.copyOf(data.discovered)).codec();
    private static final SavedDataType<RecipeKnowledge> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(WhiteHour.ID, "knowledge"),
            () -> new RecipeKnowledge(List.of()), CODEC, null);

    private final List<ResourceKey<Recipe<?>>> discovered = new ArrayList<>(INSTRUMENTS.size());

    RecipeKnowledge(List<ResourceKey<Recipe<?>>> saved) {
        for (var id : INSTRUMENTS) if (saved.contains(id)) discovered.add(id);
    }

    public static void init() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> share(server, handler.player));
    }

    public static boolean canCraft(ServerRecipeBook book, ResourceKey<Recipe<?>> id) {
        return !INSTRUMENTS.contains(id) || book.contains(id);
    }

    public static boolean canAutomate(ServerLevel level, ResourceKey<Recipe<?>> id) {
        return !INSTRUMENTS.contains(id) || level.getServer().getDataStorage().computeIfAbsent(TYPE).discovered(id);
    }

    boolean discovered(ResourceKey<Recipe<?>> id) {
        return discovered.contains(id);
    }

    // Include grants from commands and data packs, even if the player never holds a note.
    public static void bookChanged(ServerPlayer player, Collection<RecipeHolder<?>> changed) {
        for (var recipe : changed) {
            if (!INSTRUMENTS.contains(recipe.id())) continue;
            share(player.level().getServer(), player);
            // /recipe take must also invalidate a result already sitting in either crafting grid.
            if (player.containerMenu instanceof CraftingMenu menu) {
                menu.slotsChanged(menu.getInputGridSlots().getFirst().container);
            }
            var inventory = player.inventoryMenu;
            if (!inventory.getCraftSlots().isEmpty()) inventory.slotsChanged(inventory.getCraftSlots());
            return;
        }
    }

    private static void share(MinecraftServer server, ServerPlayer player) {
        if (!server.getDataStorage().computeIfAbsent(TYPE).discover(player.getRecipeBook())) return;
        for (var viewer : server.getPlayerList().getPlayers()) {
            if (viewer.containerMenu instanceof CrafterMenu menu) {
                // The recipe changed without an input slot changing. Refresh the read-only preview.
                menu.slotChanged(menu, 0, menu.getSlot(0).getItem());
            }
        }
    }

    boolean discover(ServerRecipeBook book) {
        boolean changed = false;
        for (var id : INSTRUMENTS) {
            if (book.contains(id) && !discovered(id)) {
                discovered.add(id);
                changed = true;
            }
        }
        if (changed) setDirty();
        return changed;
    }
}
