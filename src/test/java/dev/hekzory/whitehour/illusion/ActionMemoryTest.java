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

    @Test void preserveSoundOrderIntervalsAndRelativePositionsOnceAfterTenSeconds() {
        memory.remember(10, ORIGIN, GATE, false);
        memory.remember(18, ORIGIN.add(1, -0.5, 0), STEP, true);
        memory.remember(29, ORIGIN.add(2, -0.5, 0), STEP, true);
        memory.remember(54, ORIGIN.add(4, 0, -1), CHEST, false);
        assertTrue(memory.take(253).isEmpty());
        assertEquals(List.of(
                new ActionMemory.Beat(0, Vec3.ZERO, GATE, false),
                new ActionMemory.Beat(8, new Vec3(1, -0.5, 0), STEP, true),
                new ActionMemory.Beat(19, new Vec3(2, -0.5, 0), STEP, true),
                new ActionMemory.Beat(44, new Vec3(4, 0, -1), CHEST, false)), memory.take(254));
        assertTrue(memory.take(500).isEmpty());
    }

    @Test void ordinaryWalkingCannotStartAClipOrJoinUnrelatedActions() {
        memory.remember(1, ORIGIN, STEP, true);
        memory.remember(12, ORIGIN, STEP, true);
        assertFalse(memory.collecting());
        memory.remember(15, ORIGIN, GATE, false);
        memory.remember(77, ORIGIN, STEP, true);
        memory.remember(80, ORIGIN, CHEST, false);
        memory.remember(82, ORIGIN.add(17, 0, 0), GATE, false);
        assertTrue(memory.take(282).isEmpty());
    }

    @Test void expireOldAndForgetBothPartialAndFinishedPhrasesOnReset() {
        for (int i = 0; i < 3; i++) {
            memory.remember(i * 500, ORIGIN, GATE, false);
            memory.remember(i * 500 + 5, ORIGIN, STEP, true);
        }
        assertEquals(2, memory.take(6000).size());
        assertEquals(2, memory.take(6000).size());
        assertTrue(memory.take(6000).isEmpty());
        memory.remember(6050, ORIGIN, GATE, false);
        memory.remember(6053, ORIGIN, STEP, true);
        memory.remember(6200, ORIGIN, CHEST, false);
        memory.remember(6204, ORIGIN, STEP, true);
        memory.clear();
        assertFalse(memory.collecting());
        assertTrue(memory.take(6500).isEmpty());
    }

    @Test void anUnfinishedPhraseExpiresEvenIfNoOtherActionFollows() {
        memory.remember(10, ORIGIN, GATE, false);
        memory.remember(25, ORIGIN, STEP, true);
        assertTrue(memory.take(6010).isEmpty());
    }

    @Test void boundedHistorySurvivesRepeatedRapidActions() {
        for (int i = 0; i < 400; i++) memory.remember(i, ORIGIN, GATE, false);
        for (int i = 0; i < 8; i++) assertEquals(16, memory.take(610).size());
        assertTrue(memory.take(610).isEmpty());
    }
}
