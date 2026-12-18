package dev.hekzory.whitehour;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InstrumentReadingsTest {
    @Test void eachPhaseOccupiesOneQuarterOfTheClock() {
        int duration = 20;
        for (var phase : Phase.values()) {
            float start = phase.ordinal() * 0.25f;
            assertEquals(start, InstrumentReadings.dial(phase, duration, duration + 5));
            assertEquals(start + 0.125f, InstrumentReadings.dial(phase, duration, duration / 2));
            assertEquals(start + 0.25f, InstrumentReadings.dial(phase, duration, -5));
            duration *= 10;
        }
        assertEquals(0, InstrumentReadings.dial(Phase.CLEAR, 0, 0));
    }

    @Test void aFixedDeadlineTracksTheServerBetweenUpdates() {
        var config = new ServerConfig();
        config.clearSeconds = 83;
        var weather = new Weather(config);
        long now = 5_000_000_000L;
        long deadline = now + weather.remaining;
        int duration = Phase.CLEAR.ticks(config);
        for (int i = 1; i < duration; i++) {
            weather.tick(config, true);
            assertEquals(weather.remaining, deadline - (now + i));
            assertEquals(0.25f * i / duration, InstrumentReadings.dial(Phase.CLEAR, duration, deadline - (now + i)), 1.0e-6);
        }
    }

    @Test void needleFollowsTheServerHeightProfile() {
        assertEquals(0, InstrumentReadings.density(99, 96, 72));
        assertEquals(0.5f, InstrumentReadings.density(84, 96, 72));
        assertEquals(1, InstrumentReadings.density(58, 96, 72));
        assertEquals(0.84375f, InstrumentReadings.density(60, 90, 50));
    }

    @Test void abruptTurnsStayBoundedAndTheLanternSettles() {
        var swing = new InstrumentReadings.Swing();
        swing.advance(0.14f);
        assertTrue(swing.at(1) > 0 && swing.at(1) < 0.14f);
        assertEquals(swing.at(1) * 0.5f, swing.at(0.5f));
        for (int i = 0; i < 80; i++) {
            float previous = swing.at(1);
            swing.advance(i % 12 < 6 ? -0.25f : 0.25f);
            assertEquals(previous, swing.at(0), 0.00001);
            assertTrue(Math.abs(swing.at(1)) <= 0.22001);
        }
        for (int i = 0; i < 50; i++) swing.advance(0);
        assertEquals(0, swing.at(1), 0.001f);
    }
}
