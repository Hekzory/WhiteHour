package dev.hekzory.whitehour.illusion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;

/** Bounded, single-use phrases. A walk alone belongs to FootstepEcho. */
final class ActionMemory {
    record Beat(int delay, Vec3 offset, SoundEvent sound, boolean step) {}
    private record Phrase(int start, List<Beat> beats) {}

    private static final int CAPACITY = 8;
    private static final int MAX_BEATS = 16;
    private static final int MAX_DURATION = 8 * 20;
    private static final int PAUSE = 3 * 20;
    private static final int DELAY = 10 * 20;
    private static final int LIFETIME = 5 * 60 * 20;

    private final ArrayDeque<Phrase> phrases = new ArrayDeque<>();
    private final List<Beat> current = new ArrayList<>();
    private Vec3 anchor;
    private int start;
    private int last;

    void clear() {
        phrases.clear();
        current.clear();
        anchor = null;
    }

    void advance(int now) {
        if (anchor != null && (now - last > PAUSE || now - start > MAX_DURATION)) finish();
        while (!phrases.isEmpty() && now - phrases.getFirst().start >= LIFETIME) phrases.removeFirst();
    }

    boolean collecting() { return anchor != null; }

    void remember(int now, Vec3 point, SoundEvent sound, boolean step) {
        advance(now);
        if (anchor != null && point.distanceToSqr(anchor) > 16 * 16) finish();
        if (anchor == null) {
            if (step) return;
            start = now;
            anchor = point;
        }
        last = now;
        current.add(new Beat(now - start, point.subtract(anchor), sound, step));
        if (current.size() == MAX_BEATS) finish();
    }

    private void finish() {
        if (current.size() >= 2) {
            if (phrases.size() >= CAPACITY) phrases.removeFirst();
            phrases.addLast(new Phrase(start, List.copyOf(current)));
        }
        anchor = null;
        current.clear();
    }

    List<Beat> take(int now) {
        advance(now);
        Phrase phrase = phrases.peekFirst();
        if (phrase == null || now - phrase.start - phrase.beats.getLast().delay < DELAY) return List.of();
        return phrases.removeFirst().beats;
    }
}
