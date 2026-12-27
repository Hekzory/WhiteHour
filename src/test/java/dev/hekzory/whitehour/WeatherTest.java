package dev.hekzory.whitehour;

import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WeatherTest {
    private final ServerConfig config = new ServerConfig();
    private final Weather weather = new Weather(config);

    @Test void onlyOccupiedTicksAdvanceTheCycle() {
        for (int i = 0; i < 100; i++) assertFalse(weather.tick(config, false));
        assertEquals(0, weather.activeTicks);
        for (var phase : Phase.values()) {
            assertEquals(phase, weather.phase);
            for (int i = 1; i < phase.ticks(config); i++) assertFalse(weather.tick(config, true));
            assertTrue(weather.tick(config, true));
        }
        assertEquals(Phase.CLEAR, weather.phase);
        assertEquals(80 * 60 * 20, weather.activeTicks);
        assertEquals(64 * 60 * 20, weather.clearTicks);
    }

    @Test void savedWaveAndHeightSurviveRestartAndConfigChanges() {
        weather.enter(Phase.WHITEOUT, config);
        weather.tick(config, true);
        UUID id = UUID.randomUUID();
        weather.players.put(id, new Weather.Traveller(0.7, 620));
        var json = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow();
        config.ceiling = 123;
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(96, copy.ceiling);
        assertEquals(Phase.WHITEOUT, copy.phase);
        assertEquals(14399, copy.remaining);
        assertEquals(weather.players, copy.players);
        copy.enter(Phase.CLEAR, config);
        assertTrue(copy.players.isEmpty());
    }

    @Test void reconnectCannotRenewGrace() {
        var visitor = Weather.Traveller.NEW.join(200, config);
        assertEquals(800, visitor.join(400, config).graceUntil());
        assertEquals(0, visitor.update(config, 800, 1, 15, 5).confusion());
        visitor = visitor.update(config, 801, 1, 15, 5);
        assertEquals(1.0 / 4800, visitor.confusion(), 1e-10);
        assertEquals(0, visitor.update(config, 806, 0, 15, 5).confusion());
    }

    @Test void extendingWhiteoutOrReloadingKeepsItsRiseIndependentOfTheDeadline() {
        weather.enter(Phase.WHITEOUT, config);
        for (int i = 0; i < 200; i++) weather.tick(config, true);
        float halfway = weather.strength();
        assertEquals(0.825f, halfway, 1e-6f);
        weather.setSecondsLeft(800);
        assertEquals(halfway, weather.strength());
        config.whiteoutSeconds = 600;
        assertEquals(halfway, weather.strength());

        var json = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow();
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        for (int i = 0; i < 400; i++) copy.tick(config, false);
        assertEquals(halfway, copy.strength());
        assertEquals(16000, copy.remaining);
        for (int i = 0; i < 200; i++) copy.tick(config, true);
        assertEquals(1, copy.strength());
        copy.setSecondsLeft(86400);
        assertEquals(1, copy.strength());
        copy.enter(Phase.WHITEOUT, config);
        assertEquals(0.65f, copy.strength());
        copy.setSecondsLeft(510);
        assertEquals(1, copy.strength());
    }

    @Test void olderSavesCanResumeAWhiteoutLongerThanTheCurrentConfiguration() {
        weather.enter(Phase.WHITEOUT, config);
        var json = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow().getAsJsonObject();
        json.remove("rise_ticks");
        json.remove("rise_duration");
        json.remove("duration");
        json.remove("transition_start");
        json.addProperty("remaining", 800 * 20);
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(0.65f, copy.strength());
        assertEquals(800 * 20, copy.duration);
        for (int i = 0; i < 400; i++) copy.tick(config, true);
        assertEquals(1, copy.strength());
        json.addProperty("remaining", 510 * 20);
        assertEquals(1, Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().strength());
    }

    @Test void legacyExtendedShortWhiteoutsKeepTheirOriginalRise() {
        config.whiteoutSeconds = 1;
        weather.enter(Phase.WHITEOUT, config);
        for (int i = 0; i < 10; i++) weather.tick(config, true);
        var saved = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow().getAsJsonObject();
        saved.remove("rise_duration");
        saved.addProperty("remaining", 800 * 20);
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(weather.strength(), copy.strength());
        float before = dial(copy);
        for (int i = 0; i < 9; i++) copy.tick(config, true);
        assertEquals(1, copy.strength());
        assertTrue(dial(copy) > before);
    }

    private float dial(Weather wave) {
        var fog = new FogSnapshot(Identifier.withDefaultNamespace("overworld"), wave.ceiling, wave.denseBelow,
                50, wave.strength(), 0, 0, false, false, true, 12, List.of(), null,
                wave.activeTicks + wave.remaining, wave.duration, wave.transitionStart,
                wave.phase, wave.progress(), wave.pattern, wave.windSeed);
        return fog.dial(wave.activeTicks);
    }

    @Test void extendingTheDialPreservesItsPositionIndependentlyOfWeather() {
        config.clearSeconds = config.whiteoutSeconds = 720;
        for (Phase phase : new Phase[]{Phase.CLEAR, Phase.WHITEOUT}) {
            weather.enter(phase, config);
            weather.setSecondsLeft(360);
            float start = phase.ordinal() * 0.25f;
            float strength = weather.strength();
            assertEquals(start + 0.125f, dial(weather));
            weather.setSecondsLeft(1440);
            assertEquals(start + 0.125f, dial(weather));
            for (int i = 0; i < 720 * 20; i++) weather.tick(config, true);
            assertEquals(start + 0.1875f, dial(weather));
            weather.setSecondsLeft(86400);
            var saved = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow();
            var copy = Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
            assertEquals(start + 0.1875f, dial(copy));
            copy.setSecondsLeft(43200);
            assertEquals(start + 0.21875f, dial(copy));
            assertEquals(strength, copy.strength());
            copy.setSecondsLeft(1);
            for (int i = 0; i < 20; i++) copy.tick(config, true);
            assertEquals(start + 0.25f, dial(copy));
        }
    }

    @Test void transitionsKeepTheirPositionAcrossExtensionsReloadsAndRestarts() {
        for (var phase : new Phase[]{Phase.WARNING, Phase.RETREAT}) {
            var settings = new ServerConfig();
            weather.enter(phase, settings);
            weather.setSecondsLeft(60);
            assertEquals(0.5f, weather.progress());
            float halfway = weather.strength();
            settings.warningSeconds = settings.retreatSeconds = 240;
            assertEquals(halfway, weather.strength());
            weather.setSecondsLeft(120);
            assertEquals(halfway, weather.strength());
            for (int tick = 0; tick < 1200; tick++) weather.tick(settings, true);
            assertEquals(0.75f, weather.progress());
            weather.setSecondsLeft(86400);
            var saved = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow();
            var copy = Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
            assertEquals(0.75f, copy.progress());
            assertEquals(86400 * 20, copy.duration);
            copy.setSecondsLeft(43200);
            assertEquals(0.875f, copy.progress());
            copy.enter(phase, settings);
            assertEquals(240 * 20, copy.duration);
            assertEquals(0, copy.progress());
        }
    }

    @Test void shortWavesPeakBeforeRetreatEvenWhenExtendedMidRise() {
        for (int seconds : new int[]{1, 10, 20, 720}) {
            config.whiteoutSeconds = seconds;
            weather.enter(Phase.WHITEOUT, config);
            for (int i = 0; i < seconds * 10; i++) weather.tick(config, true);
            float strength = weather.strength();
            assertTrue(strength >= 0.825f && strength <= 1);
            weather.setSecondsLeft(seconds + 1);
            assertEquals(strength, weather.strength());
            var saved = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow();
            assertEquals(strength, Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().strength());
            while (weather.remaining > 1) weather.tick(config, true);
            assertEquals(1, weather.strength());
            assertTrue(weather.tick(config, true));
            assertEquals(1, weather.strength());
            weather.enter(Phase.WHITEOUT, config);
            while (weather.remaining > 1) weather.tick(config, true);
            assertEquals(1, weather.strength());
        }
    }

    @Test void wavePatternsHaveStableWeights() {
        int[] counts = new int[MistPattern.values().length];
        for (int i = 0; i < 100; i++) counts[MistPattern.fromPercentile(i).ordinal()]++;
        assertArrayEquals(new int[]{45, 20, 15, 10, 10}, counts);
    }

    @Test void patternSurvivesWarningRestartWhiteoutAndRetreat() {
        weather.enter(Phase.WARNING, config);
        weather.pattern = MistPattern.STILL;
        weather.windSeed = 65535;
        var json = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow();
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        for (Phase phase : new Phase[]{Phase.WARNING, Phase.WHITEOUT, Phase.RETREAT}) {
            assertEquals(phase, copy.phase);
            assertEquals(MistPattern.STILL, copy.pattern);
            assertEquals(65535, copy.windSeed);
            assertEquals(0, copy.density(copy.ceiling));
            copy.remaining = 1;
            assertTrue(copy.tick(config, true));
        }
        assertEquals(Phase.CLEAR, copy.phase);
        assertEquals(MistPattern.NORMAL, copy.pattern);
        assertEquals(0, copy.windSeed);
    }

    @Test void legacySavesFinishTheirWaveWithTheOriginalWind() {
        weather.enter(Phase.WHITEOUT, config);
        weather.remaining = 300;
        var json = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow().getAsJsonObject();
        json.remove("pattern");
        json.remove("wind_seed");
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(MistPattern.NORMAL, copy.pattern);
        assertEquals(0, copy.windSeed);
        assertEquals(300, copy.remaining);
        assertEquals(Phase.WHITEOUT, copy.phase);
    }

    @Test void warningFollowsConfiguredLengthAndDewOnlyFollowsANaturalRetreat() {
        assertEquals(0, weather.progress());
        config.warningSeconds = 16;
        weather.enter(Phase.WARNING, config);
        weather.remaining = 80;
        assertEquals(0.75f, weather.progress());
        weather.enter(Phase.RETREAT, config);
        weather.remaining = 1;
        assertTrue(weather.tick(config, true));
        assertEquals(1, weather.progress());
        for (int i = 0; i < 1200; i++) weather.tick(config, true);
        assertEquals(0.5f, weather.progress());
        float before = dial(weather);
        weather.setSecondsLeft(86400);
        assertEquals(before, dial(weather));
        assertEquals(0.5f, weather.progress());
        var json = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow().getAsJsonObject();
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(0.5f, copy.progress());
        for (int i = 0; i < 1200; i++) copy.tick(config, true);
        assertEquals(0, copy.progress());
        json.remove("cleared_at");
        assertEquals(0, Weather.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().progress());
        weather.enter(Phase.CLEAR, config);
        assertEquals(0, weather.progress());
    }

    @Test void fixedCeilingAndSmoothDensity() {
        assertEquals(1, weather.density(72));
        assertEquals(0.5f, weather.density(84));
        assertEquals(0, weather.density(96));
        assertEquals(0, weather.density(120));
        config.ceiling = 39;
        assertThrows(IllegalArgumentException.class, config::validate);
    }

    @Test void animalWarningOccursOnceEvenIfTheDeadlineMovesOrTheWorldReopens() {
        assertFalse(weather.warnAnimals());
        weather.enter(Phase.WARNING, config);
        weather.setSecondsLeft(16);
        assertFalse(weather.warnAnimals());
        weather.setSecondsLeft(15);
        assertTrue(weather.warnAnimals());
        weather.setSecondsLeft(45);
        weather.setSecondsLeft(12);
        var saved = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow().getAsJsonObject();
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertFalse(copy.warnAnimals());
        saved.remove("animals_warned");
        assertTrue(Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().warnAnimals());
        copy.enter(Phase.WHITEOUT, config);
        assertFalse(copy.warnAnimals());
        config.warningSeconds = 4;
        copy.enter(Phase.WARNING, config);
        assertFalse(copy.warnAnimals());
        copy.setSecondsLeft(1);
        assertTrue(copy.warnAnimals());
    }

    @Test void onlyOneLightDrawPerTravellerPerWaveEvenWhenTheDrawMisses() {
        var visitor = Weather.Traveller.NEW;
        var rng = new java.util.Random(0); // First draw hits, second misses.
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        weather.enter(Phase.WHITEOUT, config);
        weather.players.put(first, visitor);
        weather.players.put(second, visitor);
        assertTrue(weather.drawLight(first, rng));
        assertFalse(weather.drawLight(second, rng));
        weather.setSecondsLeft(86400);
        for (var id : new UUID[]{first, second}) {
            var joined = weather.players.get(id).join(100, config).update(config, 500, 0, 15, 5);
            assertTrue(joined.lightDrawn());
            weather.players.put(id, joined);
        }
        var saved = Weather.CODEC.encodeStart(JsonOps.INSTANCE, weather).getOrThrow().getAsJsonObject();
        var copy = Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        for (var id : new UUID[]{first, second}) assertFalse(copy.drawLight(id, new java.util.Random(0)));
        saved.getAsJsonObject("players").getAsJsonObject(first.toString()).remove("light_drawn");
        assertTrue(Weather.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().drawLight(first, new java.util.Random(0)));
        copy.enter(Phase.WARNING, config);
        copy.enter(Phase.WHITEOUT, config);
        copy.players.put(first, Weather.Traveller.NEW);
        assertTrue(copy.drawLight(first, new java.util.Random(0)));
        assertFalse(IllusionCue.VISUAL.contains("wisp"));
        assertTrue(IllusionCue.visual("wisp"));
        assertFalse(IllusionCue.isFigure("wisp"));
    }
}
