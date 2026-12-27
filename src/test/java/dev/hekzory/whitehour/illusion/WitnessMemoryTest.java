package dev.hekzory.whitehour.illusion;

import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WitnessMemoryTest {
    private static final Vec3 GATE_POS = new Vec3(481, 69, -120);
    private static final SoundEvent GATE = sound("block.fence_gate.open");
    private static final SoundEvent STEP = sound("block.wood.step");
    private static final SoundEvent ARROW = sound("entity.arrow.shoot");
    private final WitnessMemory seen = new WitnessMemory();
    private final ActionMemory own = new ActionMemory();

    private static SoundEvent sound(String id) {
        return SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(id));
    }

    private void gateAndStep(int tick, int actor) {
        seen.remember(tick, actor, GATE_POS, GATE, false);
        seen.remember(tick + 12, actor, GATE_POS.add(1, 0, 0), STEP, true);
    }

    private List<ActionMemory.Beat> choose(int now, ActionMemory personal, boolean preferWitness) {
        var result = new java.util.ArrayList<ActionMemory.Beat>();
        seen.replay(now, personal, preferWitness, result::addAll);
        return result;
    }

    @Test void failedPlacementSpendsNeitherThePhraseNorTheWitnessCooldown() {
        gateAndStep(10, 2);
        seen.remember(85, 8, GATE_POS, ARROW, false);
        seen.remember(90, 8, GATE_POS, STEP, true);
        assertEquals(ActionMemory.Replay.BLOCKED, seen.replay(300, own, true, beats -> false));
        assertEquals(ARROW, choose(301, own, true).getFirst().sound());
        assertTrue(choose(2700, own, true).isEmpty());
        assertEquals(GATE, choose(2701, own, true).getFirst().sound());
        assertTrue(choose(5200, own, true).isEmpty());
    }

    @Test void simultaneousPerformersCannotSpliceTheirActionsTogether() {
        seen.remember(10, 4, GATE_POS, GATE, false);
        seen.remember(12, 9, GATE_POS, ARROW, false);
        seen.remember(16, 9, GATE_POS, STEP, true);
        seen.remember(19, 4, GATE_POS.add(2, 0, 0), STEP, true);
        assertTrue(choose(218, own, true).isEmpty());
        assertEquals(List.of(
                new ActionMemory.Beat(0, Vec3.ZERO, GATE, false),
                new ActionMemory.Beat(9, new Vec3(2, 0, 0), STEP, true)), choose(219, own, false));
        assertTrue(choose(3000, own, false).isEmpty());
    }

    @Test void walkingCannotStartAPhraseAndPerformerIsReleasedAfterAPause() {
        seen.remember(1, 2, GATE_POS, STEP, true);
        assertFalse(seen.collecting());
        seen.remember(10, 2, GATE_POS, ARROW, false);
        assertTrue(seen.collecting());
        seen.advance(71);
        assertFalse(seen.collecting());
        gateAndStep(80, 8);
        assertEquals(GATE, choose(300, own, true).getFirst().sound());
    }

    @Test void onlyWitnessedPhrasesHaveAnExtraTwoMinuteCooldown() {
        gateAndStep(10, 2);
        gateAndStep(85, 8);
        own.remember(85, GATE_POS, ARROW, false);
        own.remember(90, GATE_POS, STEP, true);
        assertEquals(GATE, choose(300, own, true).getFirst().sound());
        assertEquals(ARROW, choose(301, own, true).getFirst().sound());
        assertTrue(choose(2699, own, false).isEmpty());
        assertEquals(GATE, choose(2700, own, true).getFirst().sound());
    }

    @Test void ordinarySelectionPrefersOwnActionsAndCanFallBackToAWitnessedPhrase() {
        own.remember(1, GATE_POS, ARROW, false);
        own.remember(2, GATE_POS, STEP, true);
        gateAndStep(10, 2);
        assertEquals(ARROW, choose(300, own, false).getFirst().sound());
        assertEquals(GATE, choose(301, own, false).getFirst().sound());
    }

    @Test void staleAndClearedHistoryCannotBeReplayed() {
        gateAndStep(1, 1);
        assertTrue(choose(6001, own, true).isEmpty());
        gateAndStep(6100, 2);
        seen.advance(6200);
        gateAndStep(6210, 3);
        seen.clear();
        assertFalse(seen.collecting());
        assertTrue(choose(6500, own, true).isEmpty());
    }
}
