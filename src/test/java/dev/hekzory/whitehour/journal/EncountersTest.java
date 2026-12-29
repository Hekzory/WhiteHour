package dev.hekzory.whitehour.journal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EncountersTest {
    private final Encounters.Window window = new Encounters.Window();

    @Test void onlyTheRecipientCanConfirmTheActualCueOnce() {
        window.sent("wisp", 20);
        assertFalse(new Encounters.Window().accept(Observation.WISP, 21));
        assertFalse(window.accept(Observation.FIGURE, 21));
        assertFalse(window.accept(Observation.SIGNAL, 21));
        assertTrue(window.accept(Observation.WISP, 22));
        assertFalse(window.accept(Observation.WISP, 23));
    }

    @Test void oneVisibleFigureDoesNotConsumeTheChanceToSeeBoth() {
        window.sent("pair", 1);
        assertTrue(window.accept(Observation.FIGURE, 3));
        assertTrue(window.accept(Observation.PAIR, 10));
        assertFalse(window.accept(Observation.PAIR, 11));
        window.sent("silhouette", 12);
        assertFalse(window.accept(Observation.PAIR, 20));
    }

    @Test void aTurnCanTakeTimeButAnOldEncounterCannotBeReplayed() {
        window.sent("latecomer", 8);
        assertTrue(window.accept(Observation.FIGURE, 134));
        window.sent("crossing", 200);
        assertFalse(window.accept(Observation.FIGURE, 401));
    }

    @Test void distinguishRealBellsMistSoundsAndVisibleCurls() {
        window.sent("bell", 0);
        window.sent("passerby", 1);
        assertFalse(window.accept(Observation.BELL, 2));
        assertFalse(window.accept(Observation.STEPS, 3));
        window.bell(Observation.BELL, 4);
        window.sent("footsteps", 5);
        assertFalse(window.accept(Observation.RETREAT, 6));
        assertTrue(window.accept(Observation.BELL, 7));
        assertTrue(window.accept(Observation.STEPS, 12));
        assertTrue(window.accept(Observation.PASSERBY, 13));
        assertThrows(IllegalArgumentException.class, () -> window.bell(Observation.HEIGHT, 14));
    }
}
