package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.journal.Encounters;
import dev.hekzory.whitehour.journal.Observation;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;

final class Instruments {
    private static final Map<ServerLevel, Set<BlockPos>> BELLS = new HashMap<>();

    private static final BellPattern CHIMES = new BellPattern();
    private static final SoundEvent WARNING = bell("warning_bell");
    private static final SoundEvent ALL_CLEAR = bell("clear_bell");

    private Instruments() {}

    private static SoundEvent bell(String name) {
        return SoundEvent.createFixedRangeEvent(Identifier.fromNamespaceAndPath(WhiteHour.ID, name), BellPattern.RANGE);
    }

    static void init(Block lamp) {
        Registry.register(BuiltInRegistries.SOUND_EVENT, WARNING.location(), WARNING);
        Registry.register(BuiltInRegistries.SOUND_EVENT, ALL_CLEAR.location(), ALL_CLEAR);
        Identifier gauge = Identifier.fromNamespaceAndPath("whitehour", "gauge_post");
        var gaugeKey = ResourceKey.create(Registries.BLOCK, gauge);
        Block post = Registry.register(BuiltInRegistries.BLOCK, gaugeKey, new GaugePostBlock(
                BlockBehaviour.Properties.of().setId(gaugeKey).noOcclusion().strength(1.5F).sound(BlockSoundSets.WOOD)));
        WardSystem.registerBlockItem(gauge, post, GaugePostItem::new);

        var clockKey = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("whitehour", "mist_clock"));
        Item clock = Registry.register(BuiltInRegistries.ITEM, clockKey, new MistClock(new Item.Properties().setId(clockKey)));
        var journalKey = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(WhiteHour.ID, "field_journal"));
        Item journal = Registry.register(BuiltInRegistries.ITEM, journalKey,
                new FieldJournalItem(new Item.Properties().setId(journalKey)));
        var tab = ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("tools_and_utilities"));
        CreativeModeTabEvents.modifyOutputEvent(tab).register(output -> {
            output.accept(clock);
            output.accept(journal);
        });
        registerTab(lamp, List.of(lamp.asItem(), post.asItem(), clock, journal));

        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof BellBlockEntity) {
                BELLS.computeIfAbsent(level, key -> new HashSet<>()).add(entity.getBlockPos());
            }
        });
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof BellBlockEntity) {
                var bells = BELLS.get(level);
                if (bells != null && bells.remove(entity.getBlockPos()) && bells.isEmpty()) BELLS.remove(level);
            }
        });
    }

    private static void registerTab(Block lamp, List<Item> instruments) {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath(WhiteHour.ID, "instruments"),
                FabricCreativeModeTab.builder()
                        .title(Component.translatable("itemGroup.whitehour.instruments"))
                        .icon(() -> lamp.asItem().getDefaultInstance())
                        .displayItems((parameters, output) -> {
                            instruments.forEach(output::accept);
                            // A block can support a lantern from both sides. Respect the world's tags.
                            var blocks = parameters.holders().lookupOrThrow(Registries.BLOCK);
                            var supplies = new LinkedHashSet<Item>();
                            for (var tag : List.of(WardLantern.BASES, WardLantern.MOUNTS)) {
                                for (var block : blocks.getTagOrEmpty(tag)) supplies.add(block.value().asItem());
                            }
                            supplies.add(Items.BELL);
                            supplies.remove(Items.AIR);
                            supplies.removeAll(instruments);
                            supplies.forEach(item -> output.accept(item, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY));
                        }).build());
    }

    static void warn(MinecraftServer server) {
        var strike = CHIMES.start(WhiteHour.phase().equals("warning"), WhiteHour.activeTicks());
        ring(server, strike == BellPattern.Strike.WARNING ? WARNING : ALL_CLEAR);
    }

    static void tick(MinecraftServer server) {
        if (CHIMES.repeat(WhiteHour.activeTicks(), WhiteHour.phase().equals("warning"))) ring(server, WARNING);
    }

    // Re-evaluate the nearest loaded bell on every stroke. Removed bells stay silent.
    private static void ring(MinecraftServer server, SoundEvent chime) {
        var sound = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(chime);
        for (ServerLevel level : server.getAllLevels()) {
            if (!WhiteHour.enabled(level)) continue;
            var bells = BELLS.get(level);
            if (bells == null) continue;
            for (ServerPlayer player : level.players()) {
                var pos = BellPattern.nearest(bells, player.position());
                if (pos == null) continue;
                Encounters.bell(player, chime == WARNING ? Observation.BELL : Observation.RETREAT);
                // Broadcasting both bells would double every stroke in overlapping villages.
                player.connection.send(new ClientboundSoundPacket(sound, SoundSource.BLOCKS,
                        pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 0.72F, 1F, level.getRandom().nextLong()));
            }
        }
    }

    static void clear() {
        CHIMES.reset();
        BELLS.clear();
    }
}
