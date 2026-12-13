package dev.hekzory.whitehour;

import com.mojang.serialization.JsonOps;
import java.util.UUID;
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

    @Test void fixedCeilingAndSmoothDensity() {
        assertEquals(1, weather.density(72));
        assertEquals(0.5f, weather.density(84));
        assertEquals(0, weather.density(96));
        assertEquals(0, weather.density(120));
        config.ceiling = 39;
        assertThrows(IllegalArgumentException.class, config::validate);
    }
}
