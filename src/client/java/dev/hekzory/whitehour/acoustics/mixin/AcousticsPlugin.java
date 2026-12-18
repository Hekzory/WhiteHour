package dev.hekzory.whitehour.acoustics.mixin;

import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;

/** Keep the optional target out of Mixin's class lookup on a plain Fabric installation. */
public final class AcousticsPlugin implements IMixinConfigPlugin {
    @Override public List<String> getMixins() {
        return FabricLoader.getInstance().isModLoaded("sound_physics_remastered")
                ? List.of("SoundPhysicsMixin") : List.of();
    }
}
