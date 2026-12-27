package dev.hekzory.capture;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.JadeIds;

/** Observe Jade's actual HUD. A block under the crosshair alone does not mean a tooltip was drawn. */
public final class JadeCapture implements IWailaPlugin {
    private static final Identifier READINGS = Identifier.fromNamespaceAndPath("whitehour", "instruments");
    private static final BlockPos GAUGE = new BlockPos(3, 70, 3);
    private static final BlockPos LANTERN = new BlockPos(0, 70, 3);
    private static final boolean PLAIN = Boolean.getBoolean("capture.plainJade");
    private static String drawn;

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        // Also cover the mod's projected reading when Jade's overlay is toggled off.
        registration.addBeforeRenderCallback((box, animation, graphics, accessor) -> {
            if (Scenes.besideJade()) {
                // Reproduce a left-aligned Jade layout over the offhand reading.
                animation.rect.setPosition(Math.max(8, graphics.guiWidth() / 16), graphics.guiHeight() / 2 - 38);
            }
            return Scenes.inspectingBlock();
        });
        registration.addAfterRenderCallback((box, animation, graphics, accessor) -> {
            if (!(accessor instanceof BlockAccessor block) || animation.alpha < 0.99f) return;
            boolean gauge = GAUGE.equals(block.getPosition());
            if (!gauge && !LANTERN.equals(block.getPosition())) return;
            // Jade may still be fading out the previous target after a teleport.
            var tooltip = box.getTooltip();
            String key = gauge ? "block.whitehour.gauge_post" : "block.whitehour.ward_lantern";
            if (!Component.translatable(key).getString().equals(tooltip.getString(JadeIds.CORE_OBJECT_NAME))) return;
            if (tooltip.get(READINGS).size() != (PLAIN ? 0 : 3)) return;
            drawn = gauge ? "jade_gauge" : "jade_lantern";
        });
    }

    static boolean rendered(String scene) {
        boolean matches = scene.equals(drawn);
        drawn = null;
        return matches;
    }
}
