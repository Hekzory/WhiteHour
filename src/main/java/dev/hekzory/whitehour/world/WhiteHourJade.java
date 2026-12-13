package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;

/** Jade loads this entrypoint only when installed. Neither query activates an instrument. */
public final class WhiteHourJade implements IWailaPlugin, IServerDataProvider<BlockAccessor> {
    static final Identifier ID = Identifier.fromNamespaceAndPath(WhiteHour.ID, "instruments");
    static final StreamCodec<RegistryFriendlyByteBuf, List<Component>> LINES =
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(3));

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(this, WardLanternBlock.class);
        registration.registerBlockDataProvider(this, GaugePostBlock.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        // Keep Jade's tooltip API and Minecraft GUI classes out of the dedicated server.
        FabricLoader.getInstance().getEntrypoints("whitehour:jade_client", IBlockComponentProvider.class)
                .forEach(provider -> {
                    registration.registerBlockComponent(provider, WardLanternBlock.class);
                    registration.registerBlockComponent(provider, GaugePostBlock.class);
                });
    }

    @Override
    public Identifier getUid() {
        return ID;
    }

    @Override
    public boolean shouldRequestData(BlockAccessor accessor) {
        return accessor.isServerConnected() && accessor.getPlayer().isWithinBlockInteractionRange(accessor.getPosition(), 0);
    }

    @Override
    public void appendServerData(CompoundTag data, BlockAccessor accessor) {
        // Jade can send the previous reading back in a request and supports extended reach.
        data.remove(ID.toString());
        if (!(accessor.getPlayer() instanceof ServerPlayer player) || player.isSpectator()) return;
        if (!(player.pick(player.blockInteractionRange(), 1, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(accessor.getPosition())) return;

        List<Component> reading;
        if (accessor.getBlockEntity() instanceof WardLantern lamp) {
            reading = lamp.inspection();
        } else if (accessor.getBlock() instanceof GaugePostBlock) {
            reading = WardSystem.postInspection(player.level(), accessor.getPosition());
        } else {
            return;
        }
        data.put(ID.toString(), accessor.encodeAsNbt(LINES, reading));
    }
}
