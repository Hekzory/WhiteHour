package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.illusion.ActionMemory.Replay;
import java.util.List;
import java.util.function.Predicate;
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

    Replay replay(int now, ActionMemory own, boolean preferWitness, Predicate<List<ActionMemory.Beat>> queue) {
        if (now < readyAt) return own.replay(now, queue);
        if (!preferWitness) {
            Replay personal = own.replay(now, queue);
            if (personal != Replay.EMPTY) return personal;
        }
        Replay result = observed.replay(now, queue);
        if (result == Replay.QUEUED) readyAt = now + COOLDOWN;
        if (result == Replay.EMPTY && preferWitness) return own.replay(now, queue);
        return result;
    }
}
