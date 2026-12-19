package dev.hekzory.whitehour.illusion;

import java.util.List;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;

/** One nearby performer at a time. Completed phrases have no link back to the performer. */
final class WitnessMemory {
    private static final int COOLDOWN = 2 * 60 * 20;

    private final ActionMemory observed = new ActionMemory();
    private int performer;
    private int readyAt;

    void clear() {
        observed.clear();
        performer = readyAt = 0;
    }

    boolean collecting() { return observed.collecting(); }

    void advance(int now) {
        observed.advance(now);
        if (!observed.collecting()) performer = 0;
    }

    void remember(int now, int entityId, Vec3 point, SoundEvent sound, boolean step) {
        advance(now);
        if (observed.collecting() && performer != entityId) return;
        observed.remember(now, point, sound, step);
        performer = observed.collecting() ? entityId : 0;
    }

    List<ActionMemory.Beat> choose(int now, ActionMemory own, boolean preferWitness) {
        if (now < readyAt) return own.take(now);
        if (!preferWitness) {
            var personal = own.take(now);
            if (!personal.isEmpty()) return personal;
        }
        var beats = observed.take(now);
        if (beats.isEmpty()) return preferWitness ? own.take(now) : List.of();
        readyAt = now + COOLDOWN;
        return beats;
    }
}
