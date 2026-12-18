package dev.hekzory.whitehour.render.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ClientLevel.class)
public interface ClientLevelAccessor {
    // Vanilla applies the player's Hide Lightning Flashes preference in this getter.
    @Invoker("getSkyFlashTime")
    int whitehour$skyFlashTime();
}
