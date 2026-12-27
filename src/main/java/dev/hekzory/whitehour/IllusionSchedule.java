package dev.hekzory.whitehour;

import dev.hekzory.whitehour.illusion.IllusionSite;
import dev.hekzory.whitehour.illusion.LightDrift;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import net.minecraft.world.phys.Vec3;

/** One server-side schedule per exposed player. Only the chosen cue goes over the wire. */
final class IllusionSchedule {
    @FunctionalInterface
    interface Survey {
        Set<IllusionSite> around(boolean landmarks);
    }

    private static final List<String> SOUNDS = List.of("parallel", "creak", "rockfall", "memory", "bell", "silence", "presence");
    private final Map<String, Long> ready = new HashMap<>();
    private Vec3 previous;
    private String last;
    private long nextEvent;
    private long echoUntil;
    private int walking;
    private int soundsSinceFigure;

    // Cancel a pending echo on entry. The wave's history and deadlines still apply on exit.
    void shelter() {
        previous = null;
        echoUntil = 0;
        walking = 0;
    }

    String tick(ServerConfig config, MistPattern pattern, RandomGenerator random, long now, int elapsed,
                Vec3 position, boolean onFoot, float confusion, Survey survey) {
        if (previous == null || position.distanceToSqr(previous) > 16 * 16) {
            previous = position;
            walking = 0;
            echoUntil = 0;
            nextEvent = Math.max(nextEvent, now + 100);
            return null;
        }
        double step = 0.05 * elapsed;
        boolean moving = onFoot && position.subtract(previous).horizontalDistanceSqr() > step * step;
        boolean stopped = !moving && onFoot && walking >= 12;
        walking = moving ? walking + elapsed : 0;
        previous = position;
        if (confusion < 0.20f || now < nextEvent) return null;

        // Only a reserved echo can use a stop. A frequent stop must never take
        // the slot of a figure or another sound. Give missed echoes one redraw.
        String cue;
        if (echoUntil != 0) {
            if (moving && now < echoUntil) return null;
            cue = stopped && now <= echoUntil ? "footsteps" : choose(config, random, now, survey, confusion, false);
        } else {
            cue = choose(config, random, now, survey, confusion, stopped || walking >= 12);
            if (cue.equals("footsteps") && !stopped) {
                echoUntil = now + 120;
                return null;
            }
        }
        defer(config, pattern, random, now, cue);
        return cue;
    }

    void defer(ServerConfig config, MistPattern pattern, RandomGenerator random, long now, String cue) {
        int interval = pattern.intervalTicks(config.intervalSeconds);
        int repeatDelay = switch (cue) {
            case "silence", "bell" -> 5;
            case "memory" -> 6;
            case "footsteps", "presence" -> 3;
            default -> IllusionCue.visual(cue) ? 6 : 2;
        };
        echoUntil = 0;
        last = cue;
        ready.put(cue, now + (long) repeatDelay * interval);
        soundsSinceFigure = IllusionCue.visual(cue) ? 0 : soundsSinceFigure + 1;
        nextEvent = now + (cue.equals("silence") ? interval * 2
                : random.nextInt(interval * 2 / 3, interval * 4 / 3 + 1));
        // A short configured interval must still leave room for the eight-second sequence.
        if (cue.equals("memory")) nextEvent = Math.max(nextEvent, now + 9 * 20);
        if (cue.equals("wisp")) reserveLight(now);
    }

    void reserveLight(long now) {
        nextEvent = Math.max(nextEvent, now + LightDrift.TICKS);
    }

    private boolean available(String cue, long now) {
        return !cue.equals(last) && now >= ready.getOrDefault(cue, 0L);
    }

    private String choose(ServerConfig config, RandomGenerator random, long now, Survey survey,
                          float confusion, boolean canEcho) {
        if (confusion >= 0.60f && config.silhouettes && soundsSinceFigure > 0
                && (soundsSinceFigure >= 3 || random.nextInt(3) == 0)) {
            var figures = new ArrayList<String>();
            Set<IllusionSite> landmarks = null;
            for (String cue : IllusionCue.VISUAL) {
                if (!available(cue, now)) continue;
                if (cue.equals("watcher") || cue.equals("waiting")) {
                    if (landmarks == null) landmarks = survey.around(true);
                    add(figures, cue, landmarks);
                } else figures.add(cue);
            }
            if (!figures.isEmpty()) return figures.get(random.nextInt(figures.size()));
        }
        var sounds = new ArrayList<String>();
        // Below 40% disorientation only a rustle depends on the surroundings.
        Set<IllusionSite> nearby = null;
        if (available("rustle", now)) {
            nearby = survey.around(false);
            add(sounds, "rustle", nearby);
        }
        if (canEcho && available("footsteps", now)) sounds.add("footsteps");
        if (confusion >= 0.40f) {
            for (String cue : SOUNDS) {
                if (!available(cue, now) || (cue.equals("presence") && confusion < 0.80f)) continue;
                switch (cue) {
                    case "bell", "silence", "memory" -> sounds.add(cue);
                    default -> {
                        if (nearby == null) nearby = survey.around(false);
                        add(sounds, cue, nearby);
                    }
                }
            }
        }
        // At low disorientation there may be no new sound ready yet.
        return sounds.isEmpty() ? "silence" : sounds.get(random.nextInt(sounds.size()));
    }

    private static void add(List<String> pool, String cue, Set<IllusionSite> sites) {
        int weight = IllusionSite.weight(cue, sites);
        for (int i = 0; i < weight; i++) pool.add(cue);
    }
}
