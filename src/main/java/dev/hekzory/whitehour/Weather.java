package dev.hekzory.whitehour;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** One clock for the whole save, independent of the daylight cycle and weather. */
final class Weather extends SavedData {
    private static final RandomGenerator RANDOM = RandomGenerator.getDefault();
    private static final int RISE_TICKS = 20 * 20;

    static final Codec<Weather> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("phase").forGetter(w -> w.phase.id()),
            Codec.intRange(1, 1728000).fieldOf("remaining").forGetter(w -> w.remaining),
            Codec.intRange(20, 1728000).optionalFieldOf("duration", 0).forGetter(w -> w.duration),
            Codec.floatRange(0, 1).optionalFieldOf("transition_start", 0f).forGetter(w -> w.transitionStart),
            Codec.LONG.fieldOf("active_ticks").forGetter(w -> w.activeTicks),
            Codec.LONG.fieldOf("clear_ticks").forGetter(w -> w.clearTicks),
            Codec.LONG.optionalFieldOf("cleared_at", -1L).forGetter(w -> w.clearedAt),
            Codec.intRange(0, RISE_TICKS).optionalFieldOf("rise_ticks", -1).forGetter(w -> w.riseTicks),
            Codec.intRange(1, RISE_TICKS).optionalFieldOf("rise_duration", 0).forGetter(w -> w.riseDuration),
            Codec.BOOL.optionalFieldOf("animals_warned", false).forGetter(w -> w.animalsWarned),
            Codec.INT.fieldOf("ceiling").forGetter(w -> w.ceiling),
            Codec.INT.fieldOf("dense_below").forGetter(w -> w.denseBelow),
            StringRepresentable.fromEnum(MistPattern::values).optionalFieldOf("pattern", MistPattern.NORMAL)
                    .forGetter(w -> w.pattern),
            Codec.intRange(0, MistPattern.MAX_WIND_SEED).optionalFieldOf("wind_seed", 0).forGetter(w -> w.windSeed),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Traveller.CODEC).fieldOf("players").forGetter(w -> w.players)
    ).apply(i, Weather::new));

    static final SavedDataType<Weather> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(WhiteHour.ID, "weather"),
            () -> new Weather(WhiteHour.config()), CODEC, null);

    final int ceiling;
    final int denseBelow;
    Phase phase;
    MistPattern pattern;
    int windSeed;
    int remaining;
    int duration;
    float transitionStart;
    long activeTicks;
    long clearTicks;
    private long clearedAt;
    private int riseTicks;
    private int riseDuration;
    private boolean animalsWarned;
    // The map belongs to this wave only. Clearing it also expires offline players' effects.
    final Map<UUID, Traveller> players;

    Weather(ServerConfig config) {
        this("clear", Phase.CLEAR.ticks(config), Phase.CLEAR.ticks(config), 0, 0, 0, -1, 0, 0, false,
                config.ceiling, config.denseBelow, MistPattern.NORMAL, 0, Map.of());
    }

    private Weather(String phase, int remaining, int duration, float transitionStart, long activeTicks,
                    long clearTicks, long clearedAt, int riseTicks, int riseDuration, boolean animalsWarned, int ceiling,
                    int denseBelow, MistPattern pattern, int windSeed, Map<UUID, Traveller> players) {
        this.phase = Phase.valueOf(phase.toUpperCase(java.util.Locale.ROOT));
        this.remaining = remaining;
        int original = duration > 0 ? duration : this.phase.ticks(WhiteHour.config());
        // Older saves could extend the deadline past the end of the dial's original sector.
        this.duration = Math.max(remaining, original);
        this.transitionStart = transitionStart;
        this.activeTicks = activeTicks;
        this.clearTicks = clearTicks;
        this.clearedAt = clearedAt;
        // Older saves only have the deadline. Recover their ramp once, even if the configured duration shrank.
        this.riseTicks = this.phase != Phase.WHITEOUT ? 0 : riseTicks >= 0 ? riseTicks
                : Math.clamp(original - remaining, 0, RISE_TICKS);
        this.riseDuration = this.phase != Phase.WHITEOUT ? 0 : riseDuration > 0 ? riseDuration
                : Math.min(RISE_TICKS, original - 1);
        this.animalsWarned = animalsWarned;
        this.ceiling = ceiling;
        this.denseBelow = denseBelow;
        this.pattern = pattern;
        this.windSeed = windSeed;
        this.players = new HashMap<>(players);
    }

    boolean tick(ServerConfig config, boolean occupied) {
        if (!occupied) return false;
        activeTicks++;
        if (phase == Phase.CLEAR) clearTicks++;
        if (phase == Phase.WHITEOUT && riseTicks < RISE_TICKS) riseTicks++;
        setDirty();
        if (--remaining > 0) return false;
        enter(phase.next(), config);
        // Only a completed retreat leaves dew. New saves and /stop start fully clear.
        if (phase == Phase.CLEAR) clearedAt = activeTicks;
        return true;
    }

    void enter(Phase next, ServerConfig config) {
        clearedAt = -1;
        if (next == Phase.CLEAR) {
            pattern = MistPattern.NORMAL;
            windSeed = 0;
        } else if (next == Phase.WARNING || phase == Phase.CLEAR) {
            // Operators can start a wave directly in its dense phase.
            pattern = MistPattern.fromPercentile(RANDOM.nextInt(100));
            windSeed = RANDOM.nextInt(MistPattern.MAX_WIND_SEED + 1);
        }
        animalsWarned = false;
        phase = next;
        duration = remaining = phase.ticks(config);
        transitionStart = 0;
        riseTicks = 0;
        riseDuration = phase == Phase.WHITEOUT ? Math.min(RISE_TICKS, duration - 1) : 0;
        if (phase == Phase.CLEAR || phase == Phase.WARNING) players.clear();
        setDirty();
    }

    boolean warnAnimals() {
        if (phase != Phase.WARNING || animalsWarned || remaining > 15 * 20 || progress() < 0.75f) return false;
        animalsWarned = true;
        setDirty();
        return true;
    }

    void setSecondsLeft(int seconds) {
        int ticks = seconds * 20;
        // Stretch the unfinished part of the dial's sector. Dew and the whiteout ramp keep their own clocks.
        if (ticks > remaining) {
            transitionStart = 1 - transitionLeft();
            duration = ticks;
        }
        if (phase == Phase.WHITEOUT && ticks < remaining) {
            riseTicks = Math.min(RISE_TICKS, riseTicks + remaining - ticks);
        }
        remaining = ticks;
        setDirty();
    }

    // Only transitions need a clock on the client. A clear world otherwise
    // keeps the same snapshot between ordinary five-second refreshes.
    float progress() {
        return switch (phase) {
            case WARNING, RETREAT -> 1 - transitionLeft();
            case CLEAR -> clearedAt < 0 ? 0 : Math.clamp(1 - (activeTicks - clearedAt) / 2400f, 0, 1);
            case WHITEOUT -> 0;
        };
    }

    private float transitionLeft() {
        return InstrumentReadings.sectorLeft(transitionStart, duration, remaining);
    }

    float strength() {
        return switch (phase) {
            case CLEAR -> 0;
            case WARNING -> progress() * 0.65f;
            // Even a one-second whiteout reaches full density on its last visible tick.
            case WHITEOUT -> 0.65f + 0.35f * Math.min(1, (float) riseTicks / riseDuration);
            case RETREAT -> transitionLeft();
        };
    }

    float density(double y) {
        return InstrumentReadings.density(y, ceiling, denseBelow);
    }

    // A missed draw also spends the chance. Keep it with the wave across
    // reconnects, changes of dimension, time extensions and server restarts.
    boolean drawLight(UUID id, RandomGenerator random) {
        Traveller visitor = players.get(id);
        if (phase != Phase.WHITEOUT || visitor == null || visitor.lightDrawn) return false;
        players.put(id, new Traveller(visitor.confusion, visitor.graceUntil, true));
        setDirty();
        return random.nextInt(5) == 0;
    }

    // An absolute deadline keeps reconnects from extending the grace period.
    record Traveller(double confusion, long graceUntil, boolean lightDrawn) {
        Traveller(double confusion, long graceUntil) { this(confusion, graceUntil, false); }
        static final Traveller NEW = new Traveller(0, -1);
        static final Codec<Traveller> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.doubleRange(0, 1).fieldOf("confusion").forGetter(Traveller::confusion),
                Codec.LONG.fieldOf("grace_until").forGetter(Traveller::graceUntil),
                Codec.BOOL.optionalFieldOf("light_drawn", false).forGetter(Traveller::lightDrawn)
        ).apply(i, Traveller::new));

        Traveller join(long now, ServerConfig config) {
            return graceUntil < 0 ? new Traveller(confusion, now + 20L * config.loginGraceSeconds, lightDrawn) : this;
        }

        Traveller update(ServerConfig config, long now, float density, int recoverySeconds, int elapsed) {
            double change = density > 0
                    ? density * Math.clamp(now - graceUntil, 0L, (long) elapsed) / (20.0 * config.disorientationSeconds)
                    : -elapsed / (20.0 * recoverySeconds);
            return new Traveller(Math.clamp(confusion + change, 0, 1), graceUntil, lightDrawn);
        }
    }
}
