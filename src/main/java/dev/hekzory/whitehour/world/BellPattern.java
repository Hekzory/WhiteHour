package dev.hekzory.whitehour.world;

/** Uses the world's active clock so an empty server does not advance the chimes. */
final class BellPattern {
    enum Strike { WARNING, ALL_CLEAR }

    private long next;
    private int repeats;

    Strike start(boolean warning, long now) {
        repeats = warning ? 2 : 0;
        next = now + 36;
        return warning ? Strike.WARNING : Strike.ALL_CLEAR;
    }

    boolean repeat(long now, boolean warning) {
        if (!warning) reset();
        if (repeats == 0 || now < next) return false;
        repeats--;
        next = now + 36;
        return true;
    }

    void reset() {
        repeats = 0;
    }
}
