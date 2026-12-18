package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.NameVisibility;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.resources.Identifier;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.JadeIds;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.theme.IThemeHelper;

public final class WhiteHourJadeClient implements IWailaPlugin, IBlockComponentProvider {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(this, WardLanternBlock.class);
        registration.registerBlockComponent(this, GaugePostBlock.class);
        registration.addTooltipCollectedCallback((box, accessor) -> {
            if (accessor instanceof EntityAccessor entity && entity.getEntity() instanceof RemotePlayer target
                    && NameVisibility.isHidden(target)) {
                box.getTooltip().replace(JadeIds.CORE_OBJECT_NAME,
                        IThemeHelper.get().title(target.getType().getDescription()));
            }
        });
    }

    @Override
    public Identifier getUid() {
        return WhiteHourJade.ID;
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        if (!accessor.isServerConnected()) return;
        var data = accessor.getServerData().get(getUid().toString());
        if (data != null) accessor.decodeFromNbt(WhiteHourJade.LINES, data)
                .ifPresent(lines -> lines.forEach(tooltip::add));
    }
}
