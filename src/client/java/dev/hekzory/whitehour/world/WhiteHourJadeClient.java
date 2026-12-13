package dev.hekzory.whitehour.world;

import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

public final class WhiteHourJadeClient implements IBlockComponentProvider {
    @Override
    public Identifier getUid() {
        return WhiteHourJade.ID;
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        if (!accessor.isServerConnected()) return;
        var data = accessor.getServerData().get(getUid().toString());
        if (data != null) accessor.decodeFromNbt(ComponentSerialization.STREAM_CODEC, data).ifPresent(tooltip::add);
    }
}
