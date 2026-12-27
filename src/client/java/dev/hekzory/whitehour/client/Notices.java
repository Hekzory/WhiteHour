package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.InstrumentReading;
import dev.hekzory.whitehour.InstrumentReading.Source;
import dev.hekzory.whitehour.Phase;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;

/** A manual check takes priority. A warning can share the same clock reading. */
final class Notices {
    record Lines(Component title, Component detail) {}

    private static final int READING_TICKS = 48;
    private static final int PHASE_TICKS = 60;
    private static final int MAP_COOLDOWN = 100;
    private static final Component ADVICE = Component.translatable("whitehour.hud.shelter");
    private static final Lines WARNING = new Lines(Component.translatable("whitehour.phase.warning"), ADVICE);

    private final Predicate<Hint> enabled;
    private int tick;
    private int start;
    private int end;
    private int warningEnd;
    private int nextMap;
    private InstrumentReading reading;
    private Lines message;
    private boolean map;

    Notices(Predicate<Hint> enabled) {
        this.enabled = enabled;
    }

    InstrumentReading reading() { return reading; }
    boolean map() { return map; }
    boolean active() { return tick < end; }

    void hide() {
        // A manual check may finish before the original three-second warning does.
        end = Math.max(tick, warningEnd);
        start = tick;
        reading = null;
        message = active() ? WARNING : null;
        map = false;
    }

    void advance(long now) {
        tick++;
        if (tick == end || reading != null && reading.expired(now)) hide();
    }

    void timeChanged() {
        if (reading != null && reading.source() == Source.CLOCK) hide();
    }

    boolean phase(Phase phase, long phaseEndsAt) {
        boolean announce = enabled.test(Hint.phase(phase));
        warningEnd = announce && phase == Phase.WARNING ? tick + PHASE_TICKS : 0;
        if (reading != null && reading.source() == Source.CLOCK && phase == Phase.WARNING) {
            // An operator can start the warning before the previous countdown finishes.
            reading = new InstrumentReading(reading.dimension(), Source.CLOCK, reading.hand(), reading.position(),
                    null, Component.translatable("whitehour.clock.warning"), Component.empty(), phaseEndsAt);
            return announce;
        }
        // A survey can say "Clear" and a charging lantern can pause at this boundary.
        hide();
        if (!announce) return false;
        if (phase == Phase.WARNING) return true;
        end = tick + PHASE_TICKS;
        message = new Lines(Component.translatable("whitehour.phase." + phase.id()), Component.empty());
        return true;
    }

    boolean mapDenied() {
        if (!enabled.test(Hint.MAP) || tick < nextMap) return false;
        hide();
        nextMap = tick + MAP_COOLDOWN;
        start = tick;
        end = tick + READING_TICKS;
        map = true;
        message = new Lines(Component.translatable("whitehour.map.obscured"), ADVICE);
        return true;
    }

    boolean inspect(InstrumentReading value) {
        // A disabled inspection must not displace an enabled warning.
        if (!enabled.test(Hint.reading(value.source()))) return false;
        if (reading == null || reading.source() != value.source() || reading.hand() != value.hand()
                || !reading.position().equals(value.position())) start = tick;
        end = tick + READING_TICKS;
        reading = value;
        message = null;
        map = false;
        return true;
    }

    float opacity(long now, float partial) {
        if (!active()) return 0;
        long left = end - tick;
        if (reading != null && reading.deadline() != 0) left = Math.min(left, reading.deadline() - now);
        return Math.clamp(Math.min((tick - start + partial) / 2f, (left - partial) / 4.4f), 0f, 1f);
    }

    Lines lines(long now) {
        if (reading == null) return message;
        var title = reading.title();
        var detail = reading.detail();
        if (reading.deadline() != 0) {
            long seconds = reading.secondsLeft(now);
            switch (reading.source()) {
                case CLOCK -> {
                    var time = Component.literal(digits(seconds / 60) + ":" + digits(seconds % 60));
                    if (tick < warningEnd) return new Lines(title.copy().append(" · ").append(time), ADVICE);
                    detail = time;
                }
                case GAUGE -> title = Component.translatable("whitehour.hud.grace", title, seconds);
                case LANTERN -> detail = Component.translatable("whitehour.ward.remaining", seconds);
                case POST -> { }
            }
        }
        return new Lines(title, detail);
    }

    private static String digits(long value) {
        return value < 10 ? "0" + value : Long.toString(value);
    }
}
