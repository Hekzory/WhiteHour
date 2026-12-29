package dev.hekzory.whitehour.journal;

import dev.hekzory.whitehour.FogSnapshot;
import dev.hekzory.whitehour.Phase;
import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.world.FieldJournalItem;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;

/** The book is replaceable. Discoveries and reading position belong to the player. */
public final class Journal {
    private static final AttachmentType<JournalState> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(WhiteHour.ID, "journal"),
            builder -> builder.persistent(JournalState.CODEC).copyOnDeath());

    private Journal() {}

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(JournalOpen.TYPE, JournalOpen.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(JournalRead.TYPE, JournalRead.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(JournalRead.TYPE, (read, context) -> {
            var player = context.player();
            if (!player.isAlive() || player.isSpectator() || !player.isHolding(s -> s.getItem() instanceof FieldJournalItem)) return;
            var instrument = read.page().instrument();
            if (instrument != null && !player.getRecipeBook().contains(instrument.recipe())) return;
            var state = player.getAttachedOrElse(STATE, JournalState.EMPTY);
            var next = read.apply(state);
            if (next != state) player.setAttached(STATE, next);
        });
    }

    public static void observe(ServerPlayer player, Observation fact) {
        if (!player.isAlive() || player.isSpectator()) return;
        var state = player.getAttachedOrElse(STATE, JournalState.EMPTY);
        var next = state.observe(fact);
        if (next != state) player.setAttached(STATE, next);
    }

    public static void height(ServerPlayer player, FogSnapshot previous, FogSnapshot current) {
        if (previous != null && previous.exposure() > 0 && previous.phase() == Phase.WHITEOUT
                && current.phase() == Phase.WHITEOUT && current.dimension().equals(previous.dimension())
                && player.getY() >= current.ceiling()) observe(player, Observation.HEIGHT);
    }

    public static void open(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, JournalOpen.TYPE)) return;
        var state = player.getAttachedOrElse(STATE, JournalState.EMPTY);
        var items = new ArrayList<Page>();
        for (var page : Page.values()) {
            if (page.instrument() != null && player.getRecipeBook().contains(page.instrument().recipe())) items.add(page);
        }
        var next = state.withItems(items);
        if (next != state) player.setAttached(STATE, next);
        var config = WhiteHour.config();
        ServerPlayNetworking.send(player, new JournalOpen(next, config.lanternRadius, config.preparationSeconds,
                display(player, items, Page.LANTERN), display(player, items, Page.GAUGE), display(player, items, Page.CLOCK)));
    }

    private static int display(ServerPlayer player, List<Page> items, Page page) {
        if (!items.contains(page)) return -1;
        var displays = new ArrayList<RecipeDisplayEntry>();
        player.level().recipeAccess().listDisplaysForRecipe(page.instrument().recipe(), displays::add);
        return displays.isEmpty() ? -1 : displays.getFirst().id().index();
    }
}
