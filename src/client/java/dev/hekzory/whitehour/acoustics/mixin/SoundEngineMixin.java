package dev.hekzory.whitehour.acoustics.mixin;

import com.mojang.blaze3d.audio.Channel;
import dev.hekzory.whitehour.acoustics.MistChannel;
import dev.hekzory.whitehour.acoustics.MistSound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
    // SoundEngine initializes the channel on its executor before the first volume write.
    @Inject(method = "lambda$play$0", at = @At("HEAD"))
    private static void whitehour$bind(float pitch, float gain, SoundInstance sound, float range,
                                       boolean loop, boolean stream, Vec3 point, Channel channel, CallbackInfo ci) {
        boolean spatial = !sound.isRelative() && sound.getAttenuation() == SoundInstance.Attenuation.LINEAR;
        ((MistChannel) channel).whitehour$bind(MistSound.classify(sound.getIdentifier(), sound.getSource(), spatial), point);
    }
}
