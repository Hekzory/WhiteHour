package dev.hekzory.whitehour.illusion;

import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ActionMemoryTest {
    private static final SoundEvent GATE = sound("block.fence_gate.open");
    private static final SoundEvent STEP = sound("block.wood.step");
    private static final SoundEvent CHEST = sound("block.chest.open");
    private static final Vec3 ORIGIN = new Vec3(231, 74, -118);
    private final ActionMemory memory = new ActionMemory();

    private static SoundEvent sound(String id) {
        return SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(id));
    }

    private List<ActionMemory.Beat> take(int now) {
        var result = new java.util.ArrayList<ActionMemory.Beat>();
        memory.replay(now, result::addAll);
        return result;
    }

    @Test void blockedPhrasesCanRetryButStillExpireAtTheirOriginalDeadline() {
        memory.remember(10, ORIGIN, GATE, false);
        memory.remember(20, ORIGIN, STEP, true);
        assertEquals(ActionMemory.Replay.BLOCKED, memory.replay(220, beats -> false));
        assertTrue(take(419).isEmpty());
        assertEquals(GATE, take(420).getFirst().sound());
        assertTrue(take(421).isEmpty());

        memory.remember(500, ORIGIN, GATE, false);
        memory.remember(505, ORIGIN, STEP, true);
        assertEquals(ActionMemory.Replay.BLOCKED, memory.replay(6350, beats -> false));
        assertTrue(take(6550).isEmpty());
    }

    @Test void preserveSoundOrderIntervalsAndRelativePositionsOnceAfterTenSeconds() {
        memory.remember(10, ORIGIN, GATE, false);
        memory.remember(18, ORIGIN.add(1, -0.5, 0), STEP, true);
        memory.remember(29, ORIGIN.add(2, -0.5, 0), STEP, true);
        memory.remember(54, ORIGIN.add(4, 0, -1), CHEST, false);
        assertTrue(take(253).isEmpty());
        assertEquals(List.of(
                new ActionMemory.Beat(0, Vec3.ZERO, GATE, false),
                new ActionMemory.Beat(8, new Vec3(1, -0.5, 0), STEP, true),
                new ActionMemory.Beat(19, new Vec3(2, -0.5, 0), STEP, true),
                new ActionMemory.Beat(44, new Vec3(4, 0, -1), CHEST, false)), take(254));
        assertTrue(take(500).isEmpty());
    }

    @Test void ordinaryWalkingCannotStartAClipOrJoinUnrelatedActions() {
        memory.remember(1, ORIGIN, STEP, true);
        memory.remember(12, ORIGIN, STEP, true);
        assertFalse(memory.collecting());
        memory.remember(15, ORIGIN, GATE, false);
        memory.remember(77, ORIGIN, STEP, true);
        memory.remember(80, ORIGIN, CHEST, false);
        memory.remember(82, ORIGIN.add(17, 0, 0), GATE, false);
        assertTrue(take(282).isEmpty());
    }

    @Test void expireOldAndForgetBothPartialAndFinishedPhrasesOnReset() {
        for (int i = 0; i < 3; i++) {
            memory.remember(i * 500, ORIGIN, GATE, false);
            memory.remember(i * 500 + 5, ORIGIN, STEP, true);
        }
        assertEquals(2, take(6000).size());
        assertEquals(2, take(6000).size());
        assertTrue(take(6000).isEmpty());
        memory.remember(6050, ORIGIN, GATE, false);
        memory.remember(6053, ORIGIN, STEP, true);
        memory.remember(6200, ORIGIN, CHEST, false);
        memory.remember(6204, ORIGIN, STEP, true);
        memory.clear();
        assertFalse(memory.collecting());
        assertTrue(take(6500).isEmpty());
    }

    @Test void anUnfinishedPhraseExpiresEvenIfNoOtherActionFollows() {
        memory.remember(10, ORIGIN, GATE, false);
        memory.remember(25, ORIGIN, STEP, true);
        assertTrue(take(6010).isEmpty());
    }

    @Test void boundedHistorySurvivesRepeatedRapidActions() {
        for (int i = 0; i < 400; i++) memory.remember(i, ORIGIN, GATE, false);
        for (int i = 0; i < 8; i++) assertEquals(16, take(610).size());
        assertTrue(take(610).isEmpty());
    }
}
