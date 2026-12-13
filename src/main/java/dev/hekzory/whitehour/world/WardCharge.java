package dev.hekzory.whitehour.world;

/** Deadlines advance only with clear weather, including while a chunk is unloaded. */
final class WardCharge {
    static final int IDLE = 0;
    static final int CHARGING = 1;
    static final int ACTIVE = 2;
    private long deadline;

    WardCharge(long deadline) {
        this.deadline = deadline;
    }

    long deadline() {
        return deadline;
    }

    int update(boolean onBase, long clearTicks, int preparationSeconds, boolean clear) {
        if (!onBase) {
            deadline = -1;
            return IDLE;
        }
        if (deadline < 0) {
            // Even instant preparation cannot start in the middle of a wave.
            deadline = clearTicks + Math.max(clear ? 0 : 1, preparationSeconds * 20L);
        }
        return clearTicks >= deadline ? ACTIVE : CHARGING;
    }
}
