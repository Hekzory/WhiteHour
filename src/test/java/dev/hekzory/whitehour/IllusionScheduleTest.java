package dev.hekzory.whitehour;

import java.util.HashSet;
import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IllusionScheduleTest {
    private final ServerConfig config = new ServerConfig();
    private final IllusionSchedule schedule = new IllusionSchedule();
    private final Random random = new Random(1984);

    private String tick(long now, double x, float confusion) {
        return schedule.tick(config, MistPattern.NORMAL, random, now, 5, new Vec3(x, 70, 0), true, confusion);
    }

    @Test void stoppingAfterWalkingCanTriggerAnEchoBeforeTheFallback() {
        for (int t = 0; t <= 100; t += 5) assertNull(tick(t, t / 5.0, 0.3f));
        assertEquals("footsteps", tick(105, 20, 0.3f));
        assertNull(tick(110, 20, 0.3f));
    }

    @Test void waitForExposureAndRestartAfterTeleport() {
        assertNull(tick(0, 0, 0));
        assertNull(tick(240, 0, 0.19f));
        assertNull(tick(245, 50, 0.3f));
        assertNull(tick(460, 50, 0.3f));
        assertEquals("rustle", tick(465, 50, 0.3f));
    }

    @Test void silenceAndCooldownUseTheServerInterval() {
        for (int seconds : new int[]{5, 45, 600}) {
            config.intervalSeconds = seconds;
            config.validate();
            tick(0, 0, 0.3f);
            schedule.defer(config, MistPattern.NORMAL, random, 100, "silence");
            int end = 100 + seconds * 40;
            assertNull(tick(end - 1, 0, 0.3f));
            assertEquals("rustle", tick(end + 120, 0, 0.3f));
            assertNull(tick(end + 120 + seconds * 40 / 3 - 1, 0, 0.3f));
            assertEquals("rustle", tick(end + 240 + seconds * 80 / 3, 0, 0.3f));
        }
        for (int invalid : new int[]{4, 601}) {
            config.intervalSeconds = invalid;
            assertThrows(IllegalArgumentException.class, config::validate);
        }
    }

    @Test void wavePatternScalesTheDelayWithoutChangingTheConfiguredInterval() {
        assertEquals(900, MistPattern.NORMAL.intervalTicks(config.intervalSeconds));
        assertEquals(900, MistPattern.LOW.intervalTicks(config.intervalSeconds));
        assertEquals(900, MistPattern.WINDY.intervalTicks(config.intervalSeconds));
        assertEquals(1350, MistPattern.STILL.intervalTicks(config.intervalSeconds));
        assertEquals(720, MistPattern.DEEP.intervalTicks(config.intervalSeconds));
    }

    @Test void serverCanDisableVisualCuesWhileKeepingOtherCues() {
        long time = 0;
        assertNull(tick(time, 0, 1));
        for (boolean enabled : new boolean[]{true, false}) {
            config.silhouettes = enabled;
            var cues = new HashSet<String>();
            for (int i = 0; i < 200; i++) {
                String cue = tick(time += 2500, 0, 1);
                assertTrue(IllusionCue.NAMES.contains(cue));
                cues.add(cue);
            }
            assertEquals(enabled, cues.contains("silhouette"));
            assertEquals(enabled, cues.contains("crossing"));
            assertEquals(enabled, cues.contains("passerby"));
            assertTrue(cues.contains("presence"));
        }
    }
}
