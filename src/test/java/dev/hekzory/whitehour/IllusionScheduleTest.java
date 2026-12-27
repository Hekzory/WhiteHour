package dev.hekzory.whitehour;

import dev.hekzory.whitehour.illusion.IllusionSite;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IllusionScheduleTest {
    private static final IllusionSchedule.Survey FIELD = landmarks -> landmarks
            ? Set.of(IllusionSite.TREE, IllusionSite.SIGN) : Set.of(IllusionSite.GRASS);

    private final ServerConfig config = new ServerConfig();
    private final IllusionSchedule schedule = new IllusionSchedule();
    private final Random random = new Random(1984);

    private String tick(long now, double x, float confusion) {
        return schedule.tick(config, MistPattern.NORMAL, random, now, 5, new Vec3(x, 70, 0), true, confusion, FIELD);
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
        assertNull(tick(340, 50, 0.3f));
        // A rustle no longer waits six seconds for a stop.
        assertEquals("rustle", tick(345, 50, 0.3f));
    }

    @Test void crossingAWardPreservesTheIntervalAndRepeatHistory() {
        assertNull(tick(0, 0, 0.3f));
        assertEquals("rustle", tick(100, 0, 0.3f));
        schedule.shelter();
        // The player has crossed a wide ward. The previous cue is still on cooldown.
        assertNull(tick(200, 30, 0.3f));
        assertNull(tick(300, 30, 0.3f));
        assertEquals("silence", tick(1300, 30, 0.3f));
        schedule.shelter();
        assertNull(tick(1305, 30, 0.3f));
        assertNull(tick(3095, 30, 0.3f));
        assertEquals("rustle", tick(3100, 30, 0.3f));
    }

    @Test void enteringShelterCancelsTheReservedEchoAndResetsMovement() {
        for (int t = 0; t <= 100; t += 5) assertNull(tick(t, t / 5.0, 0.3f));
        schedule.shelter();
        assertNull(tick(105, 20, 0.3f));
        assertNull(tick(200, 20, 0.3f));
        assertEquals("rustle", tick(205, 20, 0.3f));
    }

    @Test void silenceAndCooldownUseTheServerInterval() {
        for (int seconds : new int[]{5, 45, 600}) {
            config.intervalSeconds = seconds;
            config.validate();
            tick(0, 0, 0.3f);
            schedule.defer(config, MistPattern.NORMAL, random, 100, "silence");
            int end = 100 + seconds * 40;
            assertNull(tick(end - 1, 0, 0.3f));
            assertEquals("rustle", tick(end, 0, 0.3f));
            assertNull(tick(end + seconds * 40 / 3 - 1, 0, 0.3f));
            // No other sound is eligible yet, so the repeat becomes a quiet interval.
            assertEquals("silence", tick(end + seconds * 80 / 3, 0, 0.3f));
        }
        for (int invalid : new int[]{4, 601}) {
            config.intervalSeconds = invalid;
            assertThrows(IllegalArgumentException.class, config::validate);
        }
    }

    @Test void aWispCanFinishEvenInTheShortestDeepMistSlot() {
        config.intervalSeconds = 5;
        assertNull(tick(0, 0, 1));
        schedule.defer(config, MistPattern.DEEP, new Random(9), 100, "pair");
        schedule.reserveLight(100);
        assertNull(tick(173, 0, 1));
        assertNotNull(tick(175, 0, 1));
        schedule.defer(config, MistPattern.DEEP, new Random(9), 200, "wisp");
        assertNull(tick(273, 0, 1));
        assertNotNull(tick(275, 0, 1));

        config.intervalSeconds = 45;
        schedule.defer(config, MistPattern.NORMAL, random, 300, "pair");
        schedule.reserveLight(300);
        assertNull(tick(375, 0, 1));
    }

    @Test void anEchoThatFindsNoStopFallsBackOnlyOnce() {
        for (int t = 0; t < 220; t += 5) assertNull(tick(t, t / 5.0, 0.3f));
        assertEquals("rustle", tick(220, 44, 0.3f));
        assertNull(tick(225, 44, 0.3f));
    }

    @Test void shortWalksDoNotReplaceEveryEventWithFootsteps() {
        // Four seconds walking and two stationary used to claim every six-second window.
        for (MistPattern pattern : MistPattern.values()) {
            for (int seed = 0; seed < 32; seed++) {
                var schedule = new IllusionSchedule();
                var rng = new Random(seed);
                double x = 0;
                String previous = null;
                int figures = 0;
                for (int t = 0; t < config.whiteoutSeconds * 20; t += 5) {
                    if (t % 120 < 80) x++;
                    float confusion = Math.min(1, t / (20f * config.disorientationSeconds));
                    String cue = schedule.tick(config, pattern, rng, t, 5, new Vec3(x, 70, 0), true, confusion, FIELD);
                    if (cue == null) continue;
                    assertNotEquals(previous, cue);
                    if (cue.equals("footsteps")) assertEquals(80, t % 120);
                    if (IllusionCue.VISUAL.contains(cue)) {
                        assertTrue(confusion >= 0.6f);
                        assertFalse(IllusionCue.VISUAL.contains(previous));
                        figures++;
                    }
                    previous = cue;
                }
                assertTrue(figures > 0, pattern + " seed " + seed);
            }
        }
    }

    @Test void memoryIsAnAuditoryCueWithASixIntervalCooldown() {
        config.silhouettes = false;
        assertNull(tick(0, 0, 1));
        boolean heard = false;
        long last = -6000;
        for (long now = 100; now < 200_000; now += 5) {
            float confusion = now < 20_000 ? 0.39f : 0.4f;
            if (!"memory".equals(tick(now, 0, confusion))) continue;
            assertTrue(confusion >= 0.4f);
            assertTrue(now - last >= 6 * 20 * config.intervalSeconds);
            last = now;
            heard = true;
        }
        assertTrue(heard);
    }

    @Test void theShortestIntervalStillLetsAMemoryFinish() {
        config.intervalSeconds = 5;
        assertNull(tick(0, 0, 1));
        schedule.defer(config, MistPattern.DEEP, random, 10, "memory");
        assertNull(tick(189, 0, 1));
        assertNotNull(tick(190, 0, 1));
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
            // Landmark weighting makes the less common figures rarer in this forest.
            for (int i = 0; i < 1000; i++) {
                String cue = tick(time += 2500, 0, 1);
                assertTrue(IllusionCue.NAMES.contains(cue));
                cues.add(cue);
            }
            for (String cue : IllusionCue.VISUAL) assertEquals(enabled, cues.contains(cue), cue);
            assertTrue(cues.contains("presence"));
        }
    }

    @Test void inspectOnlyWhenDueAndRespectTheLocalSetting() {
        var seen = new HashSet<String>();
        int[] scans = {0};
        for (long t = 0; t < 180_000; t += 5) {
            var cue = schedule.tick(config, MistPattern.NORMAL, random, t, 5, Vec3.ZERO, false, 1, visual -> {
                scans[0]++;
                return visual ? Set.of(IllusionSite.TREE) : Set.of(IllusionSite.STONE);
            });
            if (cue != null) seen.add(cue);
        }
        assertTrue(scans[0] < 300);
        assertTrue(seen.containsAll(Set.of("watcher", "rockfall")));
        assertFalse(seen.contains("waiting") || seen.contains("rustle") || seen.contains("creak"));
    }

    @Test void skipSoundSurveyIfOnlyTheShortWalkOrSilenceCanPlay() {
        config.intervalSeconds = 5;
        var rng = new Random(9);
        int[] scans = {0};
        for (int now = 0; now <= 165; now += 5) {
            String cue = schedule.tick(config, MistPattern.DEEP, rng, now, 5, Vec3.ZERO, true, 0.30f, visual -> {
                scans[0]++;
                return Set.of(IllusionSite.GRASS);
            });
            if (now == 100) assertEquals("rustle", cue);
            else if (now == 165) assertEquals("silence", cue);
            else assertNull(cue);
        }
        assertEquals(1, scans[0]);
    }

    @Test void otherSoundsCanStillUseOneSharedSurveyDuringRustleCooldown() {
        assertNull(tick(0, 0, 0.3f));
        assertEquals("rustle", tick(100, 0, 0.3f));
        int[] scans = {0};
        assertNotNull(schedule.tick(config, MistPattern.NORMAL, random, 1400, 5, new Vec3(0, 70, 0), true,
                0.40f, visual -> {
                    scans[0]++;
                    return Set.of(IllusionSite.STONE, IllusionSite.GATE);
                }));
        assertEquals(1, scans[0]);
    }

    @Test void preferStrongLocalCluesAndLeaveSilenceIfThereIsNoMatch() {
        var empty = EnumSet.noneOf(IllusionSite.class);
        assertNull(schedule.tick(config, MistPattern.NORMAL, random, 0, 5, Vec3.ZERO, true, 0.3f, v -> empty));
        assertEquals("silence", schedule.tick(config, MistPattern.NORMAL, random, 100, 5, Vec3.ZERO, true, 0.3f, v -> empty));
        for (var site : IllusionSite.values()) {
            var places = Set.of(site);
            switch (site) {
                case SIGN -> assertTrue(IllusionSite.weight("waiting", places) > 1);
                case DOOR, GATE, HATCH -> assertTrue(IllusionSite.weight("creak", places) > 1);
                case WATER, LEAVES -> assertTrue(IllusionSite.weight("rustle", places) > 1);
                case STABLE -> assertTrue(IllusionSite.weight("presence", places) > 1);
                case PLANKS, STAIRS -> assertTrue(IllusionSite.weight("parallel", places) > 1);
                default -> { }
            }
        }
    }
}
