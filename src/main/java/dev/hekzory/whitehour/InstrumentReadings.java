package dev.hekzory.whitehour;

/** Both instruments use the server's heights and phase durations, never the daylight cycle. */
public final class InstrumentReadings {
    private InstrumentReadings() {}

    public static float density(double y, int ceiling, int denseBelow) {
        float t = (float) Math.clamp((ceiling - y) / (ceiling - denseBelow), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Clockwise from twelve. One quadrant per phase, even on a world with a long clear period. */
    public static float dial(Phase phase, int duration, long remaining) {
        return dial(phase, duration, remaining, 0);
    }

    static float dial(Phase phase, int duration, long remaining, float start) {
        if (duration <= 0) return 0;
        float elapsed = 1 - sectorLeft(start, duration, remaining);
        return (phase.ordinal() + elapsed) * 0.25f;
    }

    static float sectorLeft(float start, int duration, long remaining) {
        return (1 - start) * Math.clamp((float) remaining / duration, 0, 1);
    }

    /** A damped hinge resists changes of direction without moving the handle out of the palm. */
    public static final class Swing {
        private float previous;
        private float angle;
        private float velocity;

        public void advance(float target) {
            previous = angle;
            velocity = 0.76f * velocity + 0.21f * (target - angle);
            angle = Math.clamp(angle + velocity, -0.22f, 0.22f);
        }

        public float at(float partialTick) {
            return previous + (angle - previous) * partialTick;
        }
    }
}
