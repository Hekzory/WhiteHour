package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.NameVisibility;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.client.Hint;
import dev.hekzory.whitehour.client.JadeReadings;
import java.lang.ref.WeakReference;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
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
    private WeakReference<ITooltip> reading = new WeakReference<>(null);
    private BlockPos target;
    private int lineCount;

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
        registration.addAfterRenderCallback((box, animation, graphics, accessor) -> {
            if (animation.alpha <= 0) return;
            // Jade can render the previous tooltip while requesting the next block's data.
            boolean complete = accessor instanceof BlockAccessor block && target != null
                    && target.equals(block.getPosition()) && reading.refersTo(box.getTooltip())
                    && box.getTooltip().get(getUid()).size() == lineCount;
            // The animated rectangle is already in scaled GUI pixels, including Jade's auto-scale.
            var rect = animation.rect;
            JadeReadings.drawn(complete ? target : null, rect.getX(), rect.getY(), rect.getRight(), rect.getBottom());
        });
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> {
            target = null;
            JadeReadings.clear();
        });
    }

    @Override
    public Identifier getUid() {
        return WhiteHourJade.ID;
    }

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        if (!accessor.isServerConnected()) return;
        var hint = accessor.getBlock() instanceof WardLanternBlock ? Hint.JADE_LANTERN : Hint.JADE_POST;
        if (!ClientFog.show(hint)) return;
        var data = accessor.getServerData().get(getUid().toString());
        if (data == null) return;
        accessor.decodeFromNbt(WhiteHourJade.LINES, data).ifPresent(lines -> {
            if (lines.isEmpty()) return;
            lines.forEach(tooltip::add);
            reading = new WeakReference<>(tooltip);
            target = accessor.getPosition().immutable();
            lineCount = lines.size();
        });
    }
}
