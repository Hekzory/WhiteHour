package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;

final class Instruments {
    private static final Map<ServerLevel, Set<BlockPos>> BELLS = new HashMap<>();

    private Instruments() {}

    static void init() {
        Identifier gauge = Identifier.fromNamespaceAndPath("whitehour", "gauge_post");
        var gaugeKey = ResourceKey.create(Registries.BLOCK, gauge);
        Block post = Registry.register(BuiltInRegistries.BLOCK, gaugeKey, new GaugePostBlock(
                BlockBehaviour.Properties.of().setId(gaugeKey).noOcclusion().strength(1.5F).sound(BlockSoundSets.WOOD)));
        WardSystem.registerBlockItem(gauge, post);

        var clockKey = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("whitehour", "mist_clock"));
        Item clock = Registry.register(BuiltInRegistries.ITEM, clockKey, new MistClock(new Item.Properties().setId(clockKey)));
        var tab = ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("tools_and_utilities"));
        CreativeModeTabEvents.modifyOutputEvent(tab).register(output -> output.accept(clock));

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

    static void warn(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            if (!WhiteHour.enabled(level)) continue;
            var bells = BELLS.get(level);
            if (bells == null) continue;
            Set<BlockPos> heard = new HashSet<>();
            for (ServerPlayer player : level.players()) {
                BlockPos at = player.blockPosition();
                bells.stream().filter(pos -> pos.distSqr(at) <= 32 * 32)
                        .min(Comparator.comparingDouble(at::distSqr)).ifPresent(heard::add);
            }
            // Sound the nearest bells once without triggering village raid behaviour.
            for (BlockPos pos : heard) {
                level.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 2F, 0.8F);
            }
        }
    }

    static void clear() {
        BELLS.clear();
    }
}
