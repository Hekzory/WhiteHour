package dev.hekzory.whitehour.illusion;

import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.illusion.IllusionStats.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class IllusionStatsTest {
    private final IllusionStats stats = new IllusionStats();

    @Test void aPairOrSoundSequenceCountsOnlyOnceAndOnlyWhenPlayed() {
        var event = stats.receive();
        assertEquals(1, stats.snapshot().pending());
        assertEquals(0, stats.snapshot().played());
        event.finish(PLAYED);
        event.finish(PLAYED);
        event.reject(INTERRUPTED);
        assertEquals(0, stats.snapshot().pending());
        assertEquals(1, stats.snapshot().played());
        assertEquals(0, stats.snapshot().interrupted());
        assertEquals(0, stats.snapshot().meanSeconds());
    }

    @Test void theFirstSuccessfulFrameDefinesEachInterval() {
        var delayed = stats.receive();
        for (int i = 0; i < 20; i++) stats.tick();
        delayed.finish(PLAYED);
        stats.receive().finish(SILENCE);
        for (int i = 0; i < 100; i++) stats.tick();
        stats.receive().finish(PLAYED);
        for (int i = 0; i < 50; i++) stats.tick();
        stats.receive().finish(PLAYED);
        assertEquals(3.75, stats.snapshot().meanSeconds());
        assertEquals(4, stats.snapshot().received());
        assertEquals(3, stats.snapshot().played());
        assertEquals(1, stats.snapshot().silence());
    }

    @Test void failedPlacementAndCancelledAttemptsHaveSeparateOutcomes() {
        var ward = stats.receive();
        ward.blocked();
        ward.reject(TERRAIN);
        var alternative = stats.receive();
        alternative.blocked();
        alternative.finish(PLAYED);
        for (var reason : new IllusionStats.Outcome[]{TERRAIN, SURROUNDINGS, NO_MEMORY, MUTED, INTERRUPTED}) {
            stats.receive().finish(reason);
        }
        assertEquals(new IllusionStats.Snapshot(7, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0), stats.snapshot());
    }
}
