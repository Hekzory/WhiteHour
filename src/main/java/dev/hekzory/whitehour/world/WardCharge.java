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

    static WardCharge restore(long deadline, long anchor, long position, boolean wasHanging, boolean hanging) {
        return new WardCharge(anchor == position && wasHanging == hanging ? deadline : -1);
    }

    long deadline() {
        return deadline;
    }

    boolean ready(long clearTicks) {
        return deadline >= 0 && clearTicks >= deadline;
    }

    int update(boolean supported, boolean enabled, long clearTicks, int preparationSeconds, boolean clear) {
        if (!supported) {
            deadline = -1;
            return IDLE;
        }
        // A disabled dimension hides the field but keeps existing deadlines like an unloaded chunk.
        if (!enabled) return IDLE;
        if (deadline < 0) {
            // Even instant preparation cannot start in the middle of a wave.
            deadline = clearTicks + Math.max(clear ? 0 : 1, preparationSeconds * 20L);
        }
        return ready(clearTicks) ? ACTIVE : CHARGING;
    }
}
