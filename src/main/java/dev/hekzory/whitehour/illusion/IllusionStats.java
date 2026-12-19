package dev.hekzory.whitehour.illusion;

/** Client session totals. No locations, player identities, sounds or individual histories are retained. */
public final class IllusionStats {
    public record Snapshot(long received, long played, long terrain, long protectedArea, long surroundings,
                           long noMemory, long muted, long interrupted, long silence, long pending,
                           double meanSeconds) {}

    enum Outcome { PLAYED, TERRAIN, PROTECTED, SURROUNDINGS, NO_MEMORY, MUTED, INTERRUPTED, SILENCE }

    private final long[] totals = new long[Outcome.values().length];
    private long received;
    private long pending;
    private long exposedTicks;
    private long first;
    private long last;

    void tick() { exposedTicks++; }

    Attempt receive() {
        received++;
        pending++;
        return new Attempt();
    }

    /** One outcome per request, including pairs, delayed turns and multi-sound sequences. */
    final class Attempt {
        private boolean done;
        private boolean blocked;

        void blocked() { blocked = true; }

        void reject(Outcome fallback) {
            finish(blocked ? Outcome.PROTECTED : fallback);
        }

        void finish(Outcome outcome) {
            if (done) return;
            done = true;
            pending--;
            if (outcome == Outcome.PLAYED) {
                if (totals[outcome.ordinal()] == 0) first = exposedTicks;
                last = exposedTicks;
            }
            totals[outcome.ordinal()]++;
        }
    }

    Snapshot snapshot() {
        long played = totals[Outcome.PLAYED.ordinal()];
        double interval = played < 2 ? 0 : (last - first) / (20.0 * (played - 1));
        return new Snapshot(received, played, totals[Outcome.TERRAIN.ordinal()], totals[Outcome.PROTECTED.ordinal()],
                totals[Outcome.SURROUNDINGS.ordinal()], totals[Outcome.NO_MEMORY.ordinal()], totals[Outcome.MUTED.ordinal()],
                totals[Outcome.INTERRUPTED.ordinal()], totals[Outcome.SILENCE.ordinal()], pending, interval);
    }
}
