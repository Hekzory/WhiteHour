package dev.hekzory.whitehour.illusion.mixin;

import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/** Avoid looking up optional targets at all when Xaero's Minimap is absent. */
public final class MapPlugin implements IMixinConfigPlugin {
    @Override
    public List<String> getMixins() {
        return FabricLoader.getInstance().isModLoaded("xaerominimap")
                ? List.of("MinimapMixin", "WaypointMixin", "RadarListMixin") : List.of();
    }
}
