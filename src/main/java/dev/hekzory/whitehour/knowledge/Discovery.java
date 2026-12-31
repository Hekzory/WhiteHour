package dev.hekzory.whitehour.knowledge;

import dev.hekzory.whitehour.WhiteHour;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** The physical form of a find never changes the recipe or stores who read it. */
public enum Discovery {
    LANTERN("lantern", "ward_lantern"),
    GAUGE("gauge", "gauge_post"),
    CLOCK("clock", "mist_clock");

    private static final int PRICE = 8;
    private static final int MAX_USES = 3;

    private final String name;
    private final ResourceKey<Recipe<?>> recipe;
    private Item drawing;
    private Item tablet;
    private Block inscription;

    Discovery(String name, String recipe) {
        this.name = name;
        this.recipe = ResourceKey.create(Registries.RECIPE, id(recipe));
    }

    public ResourceKey<Recipe<?>> recipe() { return recipe; }
    public String nameKey() { return name; }
    Item drawing() { return drawing; }

    public static void init() {
        for (var find : values()) find.register();
        var tab = ResourceKey.create(Registries.CREATIVE_MODE_TAB, id("instruments"));
        CreativeModeTabEvents.modifyOutputEvent(tab).register(output -> {
            for (var find : values()) {
                output.accept(find.drawing);
                output.accept(find.tablet);
                output.accept(find.inscription);
            }
        });
        DiscoveryLoot.init();
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer && !player.isSpectator() && entity instanceof Villager villager
                    && !villager.isTrading()) {
                var data = villager.getVillagerData();
                if (data.level() == VillagerData.MAX_VILLAGER_LEVEL && data.profession().is(VillagerProfession.CARTOGRAPHER)) {
                    updateOffers(villager.getOffers(), WhiteHour.config().cartographerDrawings);
                }
            }
            return InteractionResult.PASS;
        });
    }

    // Reconcile saved offers on opening the trade screen, including after /whitehour reload.
    static void updateOffers(MerchantOffers offers, boolean enabled) {
        for (var find : values()) {
            if (!enabled) {
                offers.removeIf(offer -> offer.getResult().is(find.drawing)
                        && offer.getBaseCostA().is(Items.EMERALD) && offer.getBaseCostA().getCount() == PRICE
                        && offer.getCostB().is(Items.BOOK) && offer.getCostB().getCount() == 1
                        && offer.getMaxUses() == MAX_USES);
            } else if (offers.stream().noneMatch(offer -> offer.getResult().is(find.drawing))) {
                offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, PRICE), Optional.of(new ItemCost(Items.BOOK)),
                        new ItemStack(find.drawing), MAX_USES, 0, 0.05F));
            }
        }
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(WhiteHour.ID, path);
    }

    private boolean knownBy(ServerPlayer player) {
        return player.getRecipeBook().contains(recipe);
    }

    private boolean read(ServerPlayer player) {
        if (knownBy(player)) {
            player.sendOverlayMessage(Component.translatable("whitehour.discovery.already_known"));
            return false;
        }
        player.awardRecipesByKey(List.of(recipe));
        // A data pack can remove the recipe. Only spend a drawing when the book changed.
        return knownBy(player);
    }

    private void register() {
        drawing = registerRecord("_drawing");
        tablet = registerRecord("_tablet");
        var key = ResourceKey.create(Registries.BLOCK, id(name + "_inscription"));
        inscription = Registry.register(BuiltInRegistries.BLOCK, key, new Inscription(this,
                BlockBehaviour.Properties.of().setId(key).sound(BlockSoundSets.STONE)
                        .strength(2.0F, 6.0F).requiresCorrectToolForDrops()));
        var itemKey = ResourceKey.create(Registries.ITEM, key.identifier());
        var item = new BlockItem(inscription, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix());
        item.registerBlocks(Item.BY_BLOCK, item);
        Registry.register(BuiltInRegistries.ITEM, itemKey, item);
    }

    private Item registerRecord(String suffix) {
        var key = ResourceKey.create(Registries.ITEM, id(name + suffix));
        return Registry.register(BuiltInRegistries.ITEM, key, new RecordItem(this, new Item.Properties().setId(key)));
    }

    public static final class RecordItem extends Item {
        private final Discovery find;

        private RecordItem(Discovery find, Properties properties) {
            super(properties);
            this.find = find;
        }

        public Discovery discovery() { return find; }
        public boolean isDrawing() { return this == find.drawing; }

        @Override
        public InteractionResult use(Level level, Player player, InteractionHand hand) {
            if (player.isSpectator()) return InteractionResult.PASS;
            if (player instanceof ServerPlayer server) {
                var stack = player.getItemInHand(hand);
                if (find.read(server) && isDrawing()) stack.shrink(1);
            }
            return InteractionResult.SUCCESS;
        }
    }

    public static final class Inscription extends Block {
        private final Discovery find;

        private Inscription(Discovery find, Properties properties) {
            super(properties);
            this.find = find;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                                   BlockHitResult hit) {
            if (player.isSpectator()) return InteractionResult.PASS;
            if (player instanceof ServerPlayer server) {
                var paper = player.getMainHandItem();
                if (paper.is(Items.PAPER) && find.knownBy(server)) {
                    // One sheet only, and only after the copy fits. Reading never spends paper.
                    if (player.getInventory().add(new ItemStack(find.drawing))) paper.consume(1, player);
                } else {
                    find.read(server);
                }
            }
            return InteractionResult.SUCCESS;
        }
    }
}
