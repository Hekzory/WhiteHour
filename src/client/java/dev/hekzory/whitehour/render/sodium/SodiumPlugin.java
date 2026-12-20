package dev.hekzory.whitehour.render.sodium;

import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/** Only use the draw list layout we know. Other renderers keep full terrain. */
public final class SodiumPlugin implements IMixinConfigPlugin {
    @Override public List<String> getMixins() {
        return FabricLoader.getInstance().getModContainer("sodium")
                .filter(mod -> mod.getMetadata().getVersion().getFriendlyString().startsWith("0.9."))
                .map(mod -> List.of("BatchMixin", "DrawListMixin")).orElse(List.of());
    }
}
