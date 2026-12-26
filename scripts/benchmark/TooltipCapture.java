package dev.hekzory.capture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;

/** A client-only chest. Use the vanilla slot and item tooltip paths, including Fabric callbacks. */
final class TooltipCapture extends ContainerScreen {
    private static final String[] ITEMS = {"mist_clock", "gauge_post", "ward_lantern"};
    private int slot;

    TooltipCapture(Inventory inventory) {
        super(ChestMenu.threeRows(0, inventory), inventory, Component.translatable("container.chest"));
        for (int i = 0; i < ITEMS.length; i++) {
            var id = Identifier.fromNamespaceAndPath("whitehour", ITEMS[i]);
            menu.getContainer().setItem(i, new ItemStack(BuiltInRegistries.ITEM.getValue(id)));
        }
    }

    void select(int slot) {
        this.slot = slot;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        // The harness normally parks the mouse outside the window.
        var item = menu.getSlot(slot);
        graphics.setTooltipForNextFrame(Minecraft.getInstance().font, item.getItem(),
                leftPos + item.x + 8, topPos + item.y + 8);
    }
}
