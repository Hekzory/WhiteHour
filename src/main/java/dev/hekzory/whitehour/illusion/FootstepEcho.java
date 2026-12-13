package dev.hekzory.whitehour.illusion;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.sounds.SoundEvent;

/** A short local walking rhythm. Only ticks and material sounds survive a step. */
final class FootstepEcho {
    record Step(int tick, SoundEvent sound) {}

    private static final int TIMEOUT = 24;
    private final List<Step> history = new ArrayList<>(4);
    private float distance = -1;
    private int lastMotion;

    void clear() {
        history.clear();
        distance = -1;
    }

    /** Vanilla emits steps when moveDist passes the next integer, starting at one. */
    boolean advance(int now, float moveDist) {
        if (moveDist < distance) clear();
        if (!history.isEmpty() && now - history.getLast().tick() > TIMEOUT) history.clear();
        if (moveDist != distance) lastMotion = now;
        boolean step = distance >= 0 && moveDist > Math.max(1, Math.ceil(distance));
        distance = moveDist;
        return step;
    }

    void remember(int now, SoundEvent sound) {
        if (history.size() == 4) history.removeFirst();
        history.add(new Step(now, sound));
    }

    /** A stationary operator can request the original test cue without walking first. */
    boolean idle(int now) {
        return distance >= 0 && now - lastMotion > TIMEOUT;
    }

    List<Step> take() {
        List<Step> steps = history.size() >= 3 ? List.copyOf(history) : List.of();
        history.clear();
        return steps;
    }
}
