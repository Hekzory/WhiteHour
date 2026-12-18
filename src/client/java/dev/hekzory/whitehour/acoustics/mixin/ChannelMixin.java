package dev.hekzory.whitehour.acoustics.mixin;

import com.mojang.blaze3d.audio.Channel;
import dev.hekzory.whitehour.acoustics.MistAcoustics;
import dev.hekzory.whitehour.acoustics.MistChannel;
import dev.hekzory.whitehour.acoustics.MistSound;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Channel.class)
abstract class ChannelMixin implements MistChannel {
    @Shadow @Final private int source;
    @Shadow public abstract void setVolume(float gain);

    @Unique private MistSound whitehour$sound = MistSound.CLEAR;
    @Unique private Vec3 whitehour$point;
    @Unique private float whitehour$original;
    @Unique private float whitehour$damping;

    @Override public void whitehour$bind(MistSound sound, Vec3 position) {
        whitehour$sound = sound;
        whitehour$point = position;
        whitehour$update();
    }

    @Inject(method = "setSelfPosition", at = @At("HEAD"))
    private void whitehour$move(Vec3 point, CallbackInfo ci) {
        whitehour$point = point;
    }

    // Remember Minecraft's final gain, including sliders and Presence Footsteps' own cap.
    @ModifyVariable(method = "setVolume", at = @At("HEAD"), argsOnly = true)
    private float whitehour$mix(float gain) {
        whitehour$original = gain;
        return gain * whitehour$sound.gain(whitehour$damping);
    }

    // ChannelAccess ticks all sources here, including sounds without a tickable SoundInstance.
    @Inject(method = "updateStream", at = @At("HEAD"))
    private void whitehour$refresh(CallbackInfo ci) {
        if (whitehour$update()) setVolume(whitehour$original);
    }

    @Unique private boolean whitehour$update() {
        if (whitehour$sound == MistSound.CLEAR && whitehour$damping == 0) return false;
        float next = MistAcoustics.damping(whitehour$sound, whitehour$point);
        if (next == whitehour$damping) return false;
        if (Math.round(next * 32) != Math.round(whitehour$damping * 32)) {
            MistAcoustics.lowPass(source, Math.round(next * 32) / 32f);
        }
        whitehour$damping = next;
        return true;
    }
}
