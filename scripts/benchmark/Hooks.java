package dev.hekzory.capture.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import dev.hekzory.capture.RenderTimer;
import dev.hekzory.capture.Motion;
import dev.hekzory.capture.Scenes;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.render.FogRenderer;
import dev.hekzory.whitehour.world.WardLanternItem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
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

@Mixin(Camera.class)
abstract class CaptureCamera {
    @Shadow protected abstract void setPosition(double x, double y, double z);
    @Shadow protected abstract void setRotation(float yaw, float pitch);

    // Move the real camera before frustum culling and render state extraction.
    // The test player stays put. No server corrections or tick interpolation.
    @Inject(method = "alignWithEntity", at = @At("RETURN"))
    private void followPath(float tick, CallbackInfo info) {
        var view = Motion.view();
        if (view == null) return;
        setPosition(view.x(), view.y(), view.z());
        setRotation(view.yaw(), view.pitch());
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

@Mixin(ClientFog.class)
abstract class SteadyObserver {
    // Disorientation also changes extinction. A slower renderer would
    // otherwise see denser fog at the end of the same three-second path.
    @Inject(method = "disorientation", at = @At("HEAD"), cancellable = true)
    private static void freshAir(CallbackInfoReturnable<Float> result) {
        if (Motion.continuous()) result.setReturnValue(0f);
    }
}

// These targets are absent on builds before the contextual HUD.
@Pseudo
@Mixin(targets = "dev.hekzory.whitehour.client.ReadingHud", remap = false)
abstract class ObserveHud {
    // Called only after visibility, Jade suppression and opacity checks.
    @Inject(method = "anchor", at = @At("HEAD"))
    private static void visible(Minecraft client, @Coerce Object reading, int width, int height, int w, int h,
                                CallbackInfoReturnable<?> result) {
        Scenes.drewHud(reading != null);
    }
}

// The first warning may compile shaders on software Vulkan. Keep the
// real notification at full opacity while waiting for the rendered pose.
@Pseudo
@Mixin(targets = "dev.hekzory.whitehour.client.Notices", remap = false)
abstract class HoldWarning {
    @Shadow private int tick;
    @Shadow private int start;
    @Shadow abstract boolean active();

    @Inject(method = "advance", at = @At("HEAD"), cancellable = true)
    private void hold(long now, CallbackInfo info) {
        if (Scenes.warning() && active() && tick - start >= 4) info.cancel();
    }
}

@Pseudo
@Mixin(targets = "dev.hekzory.whitehour.InstrumentReading", remap = false)
abstract class FixedCountdown {
    @Shadow public abstract long deadline();

    // Keep the actual formatter and server deadline. Sample the same remaining time.
    @ModifyVariable(method = "secondsLeft", at = @At("HEAD"), argsOnly = true)
    private long sampleTime(long now) {
        return deadline() - 20L * (Scenes.clockWarning() ? 45 : 405);
    }
}

// The client reads its clock before the renderer's fixed game time is applied.
@Pseudo
@Mixin(targets = "dev.hekzory.whitehour.render.FieldInstruments", remap = false)
abstract class FixedDial {
    @ModifyArg(method = "dial", at = @At(value = "INVOKE",
            target = "Ldev/hekzory/whitehour/FogSnapshot;dial(J)F"), index = 0, require = 0)
    private static long sampleTime(long now) {
        var fog = ClientFog.current();
        return fog.phaseEndsAt() - fog.phaseTicks() / 2;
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
        RenderTimer.FRAME.beginFrame(RenderSystem.getDevice());
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void endFrame(CallbackInfo info) {
        RenderTimer.FRAME.endFrame();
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

// LocalLights samples the wisp on a client tick, before the render clock
// is held. The number of ticks between two frames varies on software Vulkan.
@Pseudo
@Mixin(targets = "dev.hekzory.whitehour.illusion.WanderingLight", remap = false)
abstract class FixedWisp {
    @ModifyVariable(method = "sample", at = @At("HEAD"), argsOnly = true)
    private int sampleTime(int now) {
        return Scenes.wispTime(now);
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

// Item models sample the live world before FixedClock runs. Pin the combined
// tick, partial tick and item seed, leaving the flame geometry and tint intact.
@Pseudo
@Mixin(targets = "dev.hekzory.whitehour.render.InstrumentPart", remap = false)
abstract class FixedFlame {
    @ModifyVariable(method = "*", at = @At("STORE"), name = "t", allow = 1)
    private float flameTime(float time) {
        return 12600 % 1200;
    }

    // Older models predate signalling. Keep the live tick paired with FixedSignal.
    @ModifyArg(method = "*", at = @At(value = "INVOKE",
            target = "Ldev/hekzory/whitehour/world/WardLanternItem$Signal;pulse(JF)F"), index = 1, require = 0, allow = 1)
    private float signalFraction(float partialTick) {
        return 0;
    }
}

// A teleport sets the look direction but can leave the torso turned. Fix both
// interpolation endpoints before the light sampler and the avatar read them.
@Mixin(RemotePlayer.class)
abstract class FixedWalker {
    @Inject(method = "tick", at = @At("TAIL"))
    private void faceObserver(CallbackInfo info) {
        var player = (RemotePlayer) (Object) this;
        if (!player.getGameProfile().name().equals("Walker")) return;
        player.yBodyRotO = player.yBodyRot = 180;
        player.yHeadRotO = player.yHeadRot = 180;
        player.walkAnimation.stop();
    }
}

// Hold Walker's real arm, item and mist lighting at the first pulse on both revisions.
@Mixin(WardLanternItem.class)
abstract class FixedSignal {
    @Inject(method = "signal", at = @At("HEAD"), cancellable = true)
    private static void stage(Player player, CallbackInfoReturnable<WardLanternItem.Signal> result) {
        if (Scenes.signalling() && player.getGameProfile().name().equals("Walker")) {
            result.setReturnValue(new WardLanternItem.Signal(player.level().getGameTime() - 16, false));
        }
    }
}

@Mixin(FogRenderer.class)
abstract class TimeFog {
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createCommandEncoder()Lcom/mojang/renderpearl/api/commands/CommandEncoder;"))
    private static CommandEncoder measure(GpuDevice device) {
        var encoder = device.createCommandEncoder();
        RenderTimer.FOG.begin(device, encoder);
        return encoder;
    }

    @Inject(method = "render", at = @At("RETURN"))
    private static void done(CallbackInfo ci) {
        RenderTimer.FOG.end();
    }
}
