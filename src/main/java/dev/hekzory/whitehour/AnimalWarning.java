package dev.hekzory.whitehour;

import dev.hekzory.whitehour.world.ValleyWind;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.animal.feline.Cat;
import net.minecraft.world.entity.animal.parrot.Parrot;
import net.minecraft.world.entity.animal.wolf.Wolf;

/** A single shared warning in each occupied neighbourhood. No custom poses or AI goals. */
final class AnimalWarning {
    private AnimalWarning() {}

    static void warn(List<ServerPlayer> players, int seed) {
        double angle = ValleyWind.angle(seed);
        var heard = new ArrayList<Animal>();
        for (var player : players) {
            var level = player.level();
            if (player.isSpectator() || !player.isAlive() || !WhiteHour.enabled(level)) continue;
            // Group listeners, so a pen surrounded by friends never produces a chorus.
            if (heard.stream().anyMatch(a -> a.level() == level && a.distanceToSqr(player) <= 16 * 16)) continue;
            var nearby = level.getEntitiesOfClass(Animal.class, player.getBoundingBox().inflate(12, 6, 12),
                    a -> a.distanceToSqr(player) <= 12 * 12 && idle(a));
            Animal nearest = null;
            for (var animal : nearby) {
                if (animal instanceof Chicken) {
                    // Vanilla increments this countdown until ambient clucks become eligible again.
                    animal.ambientSoundTime = Math.min(animal.ambientSoundTime, -6 * 20);
                } else if (nearest == null || animal.distanceToSqr(player) < nearest.distanceToSqr(player)) {
                    nearest = animal;
                }
            }
            if (nearest == null) continue;
            var source = nearest.position();
            if (heard.stream().anyMatch(a -> a.level() == level && a.distanceToSqr(source) <= 24 * 24)) continue;
            var look = nearest.getLookControl();
            if (!look.isLookingAtTarget()) {
                look.setLookAt(nearest.getX() + 6 * Math.cos(angle), nearest.getEyeY(),
                        nearest.getZ() + 6 * Math.sin(angle), 24, 12);
            }
            var sound = call(nearest);
            if (sound != null) {
                nearest.playSound(sound, 0.62f, nearest instanceof Cat ? 0.97f : 0.88f);
                heard.add(nearest);
            }
        }
    }

    private static boolean idle(Animal animal) {
        if (animal.getY() >= WhiteHour.ceiling() || !animal.isAlive() || animal.isBaby()
                || animal.isNoAi() || animal.isSilent() || animal.isInvisible() || animal.isSleeping()
                || animal.isVehicle() || animal.isPassenger() || animal.isInLove() || animal.getTarget() != null
                || !animal.getNavigation().isDone() || animal.hurtTime > 0) return false;
        return switch (animal) {
            case Horse horse -> !horse.isEating() && !horse.isStanding();
            case Cat cat -> !cat.isLying() && !cat.isLyingOnTopOfSleepingPlayer();
            case Wolf wolf -> !wolf.isInterested() && wolf.getPersistentAngerTarget() == null;
            case Cow cow -> true;
            case Chicken chicken -> true;
            case Parrot parrot -> parrot.onGround();
            default -> false;
        };
    }

    private static SoundEvent call(Animal animal) {
        // Use the animal's own data-driven voice, including any deliberately absent sound.
        return switch (animal) {
            case Horse horse -> SoundEvents.HORSE_BREATHE;
            case Wolf wolf -> {
                var voice = wolf.get(DataComponents.WOLF_SOUND_VARIANT);
                yield voice == null ? null : voice.value().adultSounds().whineSound().map(Holder::value).orElse(null);
            }
            case Cat cat -> {
                var voice = cat.get(DataComponents.CAT_SOUND_VARIANT);
                yield voice == null ? null : voice.value().adultSounds().purreowSound().map(Holder::value).orElse(null);
            }
            case Cow cow -> {
                var voice = cow.get(DataComponents.COW_SOUND_VARIANT);
                yield voice == null ? null : voice.value().ambientSound().map(Holder::value).orElse(null);
            }
            case Parrot parrot -> SoundEvents.PARROT_AMBIENT;
            default -> null;
        };
    }
}
