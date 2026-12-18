package dev.hekzory.whitehour.acoustics.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.hekzory.whitehour.acoustics.MistAcoustics;
import dev.hekzory.whitehour.acoustics.MistSound;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Sound Physics owns its EFX filter. Use the stronger cutoff without stacking filters or changing reflections. */
@Pseudo
@Mixin(targets = "com.sonicether.soundphysics.SoundPhysics", remap = false)
abstract class SoundPhysicsMixin {
    @ModifyArg(method = "evaluateEnvironment(IDDDLnet/minecraft/sounds/SoundSource;Lnet/minecraft/resources/Identifier;F)Lnet/minecraft/world/phys/Vec3;",
            at = @At(value = "INVOKE", target = "Lcom/sonicether/soundphysics/SoundPhysics;setEnvironment(IFFFFFFFFFF)V"),
            index = 9, require = 0)
    private static float whitehour$cutoff(float original, @Local(argsOnly = true) Identifier id,
                                          @Local(argsOnly = true) SoundSource category,
                                          @Local(argsOnly = true, ordinal = 0) double x,
                                          @Local(argsOnly = true, ordinal = 1) double y,
                                          @Local(argsOnly = true, ordinal = 2) double z) {
        MistSound sound = MistSound.classify(id, category, true);
        if (sound == MistSound.CLEAR) return original;
        float damping = MistAcoustics.damping(sound, new Vec3(x, y, z));
        return Math.min(original, MistSound.highFrequencies(damping));
    }
}
