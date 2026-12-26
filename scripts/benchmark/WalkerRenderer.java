package dev.hekzory.walker;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keep Walker's real connection, client ticks and frame limiter without drawing a second world. */
@Mixin(Minecraft.class)
abstract class WalkerRenderer {
    @Unique private boolean whitehour$joined;

    @ModifyArg(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;extract(Lnet/minecraft/client/DeltaTracker;Z)V"),
            index = 1)
    private boolean whitehour$skipLevel(boolean renderLevel) {
        if (!whitehour$joined) {
            var game = (Minecraft) (Object) this;
            if (game.player == null || game.gui.screen() != null || game.gui.overlay() != null) return renderLevel;
            try {
                Files.createFile(Path.of("walker.ready"));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
            whitehour$joined = true;
        }
        return false;
    }
}
