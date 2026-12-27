package dev.hekzory.whitehour.illusion;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;

/** Bounded, single-use phrases. A walk alone belongs to FootstepEcho. */
final class ActionMemory {
    record Beat(int delay, Vec3 offset, SoundEvent sound, boolean step) {}
    enum Replay { EMPTY, BLOCKED, QUEUED }
    private record Phrase(int start, List<Beat> beats, int readyAt) {}

    private static final int CAPACITY = 8;
    private static final int MAX_BEATS = 16;
    private static final int MAX_DURATION = 8 * 20;
    private static final int PAUSE = 3 * 20;
    private static final int DELAY = 10 * 20;
    private static final int LIFETIME = 5 * 60 * 20;

    private final List<Phrase> phrases = new ArrayList<>(CAPACITY);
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
            phrases.add(new Phrase(start, List.copyOf(current), last + DELAY));
        }
        anchor = null;
        current.clear();
    }

    Replay replay(int now, Predicate<List<Beat>> queue) {
        advance(now);
        // Keep capture order for expiry. A blocked route yields to other ready phrases.
        int first = -1;
        for (int i = 0; i < phrases.size(); i++) {
            int ready = phrases.get(i).readyAt;
            if (ready <= now && (first < 0 || ready < phrases.get(first).readyAt)) first = i;
        }
        if (first < 0) return Replay.EMPTY;
        Phrase phrase = phrases.get(first);
        if (!queue.test(phrase.beats)) {
            phrases.set(first, new Phrase(phrase.start, phrase.beats, now + DELAY));
            return Replay.BLOCKED;
        }
        phrases.remove(first);
        return Replay.QUEUED;
    }
}
