package dev.hekzory.capture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;

/** A client-only chest. Use the vanilla slot and item tooltip paths, including Fabric callbacks. */
final class TooltipCapture extends ContainerScreen {
    private static final String[] ITEMS = {"mist_clock", "gauge_post", "ward_lantern"};
    private static TooltipCapture finds;
    private static int handsReady;
    private static boolean read;
    private int slot;

    TooltipCapture(Inventory inventory) {
        this(inventory, false);
    }

    private TooltipCapture(Inventory inventory, boolean discovery) {
        super(ChestMenu.threeRows(0, inventory), inventory, Component.translatable("container.chest"));
        if (discovery) {
            slot = -1;
            int row = 0;
            for (var form : new String[]{"drawing", "tablet", "inscription"}) {
                int index = row++ * 9 + 3;
                for (var instrument : new String[]{"lantern", "gauge", "clock"}) {
                    var id = Identifier.fromNamespaceAndPath("whitehour", instrument + "_" + form);
                    var stack = new ItemStack(BuiltInRegistries.ITEM.getValue(id));
                    if (stack.isEmpty()) throw new IllegalStateException("Missing " + id);
                    menu.getContainer().setItem(index++, stack);
                }
            }
            return;
        }
        for (int i = 0; i < ITEMS.length; i++) {
            var id = Identifier.fromNamespaceAndPath("whitehour", ITEMS[i]);
            menu.getContainer().setItem(i, new ItemStack(BuiltInRegistries.ITEM.getValue(id)));
        }
    }

    static boolean discoveryReady(Minecraft game, String name) {
        game.gui.toastManager().clear();
        var player = game.player;
        if (name.equals("discovery_hands")) {
            if (game.gui.hud.isHidden()) game.gui.hud.toggle();
            if (!player.getMainHandItem().typeHolder().is(Identifier.parse("whitehour:lantern_drawing"))
                    || !player.getOffhandItem().typeHolder().is(Identifier.parse("whitehour:clock_tablet"))) return false;
            if (handsReady == 0) handsReady = player.tickCount + 65;
            return player.tickCount >= handsReady && game.levelRenderer.hasRenderedAllSections();
        }
        if (name.equals("discovery_known") && !read) {
            // Go through the server's real item interaction and wait for the book update on a
            // different form of the same recipe. Never synthesize a tooltip or grant a recipe.
            game.gui.setScreen(null);
            game.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            read = true;
            return false;
        }
        if (finds == null) finds = new TooltipCapture(player.getInventory(), true);
        if (game.gui.screen() != finds) game.gui.setScreen(finds);
        if (name.equals("discovery_items")) return true;
        String key = switch (name) {
            case "discovery_unread" -> { finds.select(3); yield "read"; }
            case "discovery_known" -> { finds.select(12); yield "known"; }
            case "discovery_copy" -> { finds.select(21); yield "copy"; }
            default -> throw new IllegalArgumentException(name);
        };
        var stack = finds.menu.getSlot(finds.slot).getItem();
        return getTooltipFromItem(game, stack).stream().anyMatch(line ->
                line.getContents() instanceof TranslatableContents text && text.getKey().equals("whitehour.tooltip." + key));
    }

    void select(int slot) {
        this.slot = slot;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        if (slot < 0) return;
        // The harness normally parks the mouse outside the window.
        var item = menu.getSlot(slot);
        graphics.setTooltipForNextFrame(Minecraft.getInstance().font, item.getItem(),
                leftPos + item.x + 8, topPos + item.y + 8);
    }
}
