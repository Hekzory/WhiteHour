package dev.hekzory.whitehour.render.sodium;

import dev.hekzory.whitehour.render.SodiumSupport;
import java.util.List;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/** Only use the draw list layout we know. Other renderers keep full terrain. */
public final class SodiumPlugin implements IMixinConfigPlugin {
    @Override public List<String> getMixins() {
        return SodiumSupport.SUPPORTED ? List.of("BatchMixin", "DrawListMixin") : List.of();
    }
}
