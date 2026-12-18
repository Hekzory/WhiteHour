package dev.hekzory.whitehour;

import java.util.random.RandomGenerator;
import net.minecraft.world.phys.Vec3;

/** One server-side schedule per exposed player. Only the chosen cue goes over the wire. */
final class IllusionSchedule {
    private Vec3 previous;
    private long nextEvent;
    private int walking;

    String tick(ServerConfig config, MistPattern pattern, RandomGenerator random, long now, int elapsed,
                Vec3 position, boolean onFoot, float confusion) {
        if (previous == null || position.distanceToSqr(previous) > 16 * 16) {
            previous = position;
            walking = 0;
            nextEvent = now + 100;
            return null;
        }
        double step = 0.05 * elapsed;
        boolean moving = onFoot && position.subtract(previous).horizontalDistanceSqr() > step * step;
        boolean stopped = !moving && onFoot && walking >= 12;
        walking = moving ? walking + elapsed : 0;
        previous = position;
        if (confusion < 0.20f || now < nextEvent) return null;

        // A pause after sustained walking is a good time to echo the last steps.
        // Allow six seconds for one before falling back to another cue.
        if (!stopped && now - nextEvent < 120) return null;
        String cue = stopped ? "footsteps" : choose(config, random, confusion);
        defer(config, pattern, random, now, cue);
        return cue;
    }

    void defer(ServerConfig config, MistPattern pattern, RandomGenerator random, long now, String cue) {
        int interval = pattern.intervalTicks(config.intervalSeconds);
        nextEvent = now + (cue.equals("silence") ? interval * 2
                : random.nextInt(interval * 2 / 3, interval * 4 / 3 + 1));
    }

    private static String choose(ServerConfig config, RandomGenerator random, float confusion) {
        if (confusion >= 0.60f && config.silhouettes && random.nextInt(3) == 0) {
            return IllusionCue.VISUAL.get(random.nextInt(IllusionCue.VISUAL.size()));
        }
        if (confusion >= 0.80f && random.nextInt(3) == 0) return "presence";
        if (confusion < 0.40f) return "rustle";
        return switch (random.nextInt(6)) {
            case 0 -> "parallel";
            case 1 -> "bell";
            case 2 -> "rustle";
            case 3 -> "silence";
            default -> "creak";
        };
    }
}
