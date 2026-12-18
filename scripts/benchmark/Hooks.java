package dev.hekzory.capture.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.hekzory.capture.Scenes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class FrameHook {
    @Inject(method = "renderFrame", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;render()V", shift = At.Shift.AFTER))
    private void capture(boolean tick, CallbackInfo info) {
        Scenes.frame((Minecraft) (Object) this);
    }
}

@Mixin(FramerateLimitTracker.class)
abstract class Uncapped {
    // Menus normally have an independent 60 FPS ceiling.
    @Inject(method = "getFramerateLimit", at = @At("HEAD"), cancellable = true)
    private void uncap(CallbackInfoReturnable<Integer> result) {
        result.setReturnValue(260);
    }
}

@Mixin(GameRenderer.class)
abstract class FixedClock {
    @Inject(method = "render", at = @At("HEAD"))
    private void fixWind(CallbackInfo info) {
        var frame = ((GameRenderer) (Object) this).gameRenderState();
        frame.lightmapRenderState.blockFactor = 1.4f; // Remove random torch flicker.
        var level = frame.levelRenderState;
        level.gameTime = 12600;
        level.worldPartialTicks = 0;
        Scenes.prepareRender(level);
    }
}

@Mixin(MouseHandler.class)
abstract class FixedMouse {
    @Inject(method = {"getScaledXPos(Lcom/mojang/blaze3d/platform/Window;)D",
            "getScaledYPos(Lcom/mojang/blaze3d/platform/Window;)D"}, at = @At("HEAD"), cancellable = true)
    private void noHover(CallbackInfoReturnable<Double> result) {
        result.setReturnValue(-1.0);
    }

    @Inject(method = {"grabMouse", "handleAccumulatedMovement"}, at = @At("HEAD"), cancellable = true)
    private void fixedView(CallbackInfo info) {
        info.cancel();
    }
}

// Draw the same apparition even when a revision consumes random numbers to schedule cues.
@Mixin(targets = "dev.hekzory.whitehour.illusion.Apparition")
abstract class FixedApparition {
    @ModifyVariable(method = "find", at = @At("HEAD"), argsOnly = true)
    private static RandomSource placement(RandomSource original) {
        return RandomSource.create(681);
    }
}

// Water and lantern sprites normally advance independently of the frozen
// world clock. Keep all atlas tick and upload work, but sample one frame.
@Mixin(SpriteContents.AnimationState.class)
abstract class FixedSprites {
    @Redirect(method = "drawToAtlas", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/texture/SpriteContents$AnimationState;frame:I"))
    private int stillFrame(SpriteContents.AnimationState sprite) {
        return 0;
    }

    @Redirect(method = "drawToAtlas", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/texture/SpriteContents$AnimationState;subFrame:I"))
    private int noInterpolation(SpriteContents.AnimationState sprite) {
        return 0;
    }
}
