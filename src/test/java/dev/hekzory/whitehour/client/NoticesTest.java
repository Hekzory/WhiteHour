package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.InstrumentReading;
import dev.hekzory.whitehour.InstrumentReading.Source;
import dev.hekzory.whitehour.Phase;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NoticesTest {
    private final ClientFog.Preferences prefs = new ClientFog.Preferences();
    private final Notices hud = new Notices(prefs::show);

    private static InstrumentReading read(Source source, long end) {
        return new InstrumentReading(Identifier.withDefaultNamespace("overworld"), source,
                InteractionHand.OFF_HAND, BlockPos.ZERO, null, Component.literal("Result"), Component.empty(), end);
    }

    private void advance(int ticks) {
        for (int i = 0; i < ticks; i++) hud.advance(i);
    }

    @Test void announceOnlyTheWarningByDefaultAndFadeOnce() {
        var all = new Notices(hint -> true);
        for (var phase : Phase.values()) {
            assertEquals(phase == Phase.WARNING, hud.phase(phase, 2400));
            assertTrue(all.phase(phase, 2400));
        }
        hud.phase(Phase.WARNING, 2400);
        assertEquals(0, hud.opacity(0, 0));
        advance(2);
        assertEquals(1, hud.opacity(2, 0));
        advance(56);
        assertTrue(hud.opacity(58, 0) < 1);
        advance(2);
        assertFalse(hud.active());
    }

    @Test void clockCombinesWithTheWarningInEitherOrder() {
        prefs.hints.put("clock", true);
        var clock = read(Source.CLOCK, 2400);
        hud.inspect(clock);
        assertEquals("02:00", hud.lines(0).detail().getString());
        hud.phase(Phase.WARNING, 2400);
        assertTrue(hud.lines(1).title().getString().contains("02:00"));
        advance(20);
        hud.inspect(clock);
        assertEquals(1, hud.opacity(20, 0));
        assertTrue(hud.lines(20).title().getString().contains("01:59"));
        advance(40);
        assertEquals("01:57", hud.lines(60).detail().getString());
        advance(8);
        assertFalse(hud.active());
    }

    @Test void onlyWhiteoutCanBeEnabledWithoutOtherMessagesTakingItsPlace() {
        var startOnly = new Notices(hint -> hint == Hint.WHITEOUT);
        for (var phase : Phase.values()) {
            assertEquals(phase == Phase.WHITEOUT, startOnly.phase(phase, 2400));
            assertEquals(phase == Phase.WHITEOUT, startOnly.active());
            if (phase != Phase.WHITEOUT) continue;
            var message = startOnly.lines(0);
            for (var source : Source.values()) assertFalse(startOnly.inspect(read(source, 0)));
            assertFalse(startOnly.mapDenied());
            assertEquals(message, startOnly.lines(0));
        }
    }

    @Test void aMutedWarningStillCorrectsTheClockWithoutAddingAdvice() {
        var clockOnly = new Notices(hint -> hint == Hint.CLOCK);
        assertTrue(clockOnly.inspect(read(Source.CLOCK, 79200)));
        assertFalse(clockOnly.phase(Phase.WARNING, 2400));
        assertEquals("02:00", clockOnly.lines(0).detail().getString());
        for (int i = 0; i < 48; i++) clockOnly.advance(i);
        assertFalse(clockOnly.active());
    }

    @Test void jadeAndManualReadingsAreIndependent() {
        assertFalse(hud.inspect(read(Source.LANTERN, 0)));
        assertFalse(hud.active());
        assertTrue(hud.inspect(read(Source.POST, 0)));
        var lantern = new Notices(hint -> hint == Hint.LANTERN || hint == Hint.JADE_POST);
        assertTrue(lantern.inspect(read(Source.LANTERN, 0)));
        assertFalse(lantern.inspect(read(Source.POST, 0)));
        assertEquals(Source.LANTERN, lantern.reading().source());
        var gauge = new Notices(hint -> hint == Hint.GAUGE || hint == Hint.JADE_LANTERN);
        assertFalse(gauge.inspect(read(Source.LANTERN, 0)));
        assertTrue(gauge.inspect(read(Source.GAUGE, 0)));
        assertFalse(gauge.inspect(read(Source.CLOCK, 1200)));
        assertEquals(Source.GAUGE, gauge.reading().source());
    }

    @Test void aForcedWarningCorrectsTheClockAndOutlivesTheReading() {
        prefs.hints.put("clock", true);
        hud.inspect(read(Source.CLOCK, 79200));
        advance(47);
        hud.phase(Phase.WARNING, 2447);
        assertTrue(hud.lines(47).title().getString().contains("02:00"));
        advance(1);
        assertNull(hud.reading());
        assertTrue(hud.active());
        advance(59);
        assertFalse(hud.active());
        hud.inspect(read(Source.CLOCK, 2447));
        hud.timeChanged();
        assertFalse(hud.active());
    }

    @Test void aWarningReplacesStaleWeatherAndCanResumeAfterAnInspection() {
        hud.inspect(read(Source.GAUGE, 0));
        assertTrue(hud.phase(Phase.WARNING, 2400));
        assertNull(hud.reading());
        var warning = hud.lines(0);
        assertFalse(hud.inspect(read(Source.CLOCK, 2400)));
        assertEquals(warning, hud.lines(0));
        hud.inspect(read(Source.POST, 0));
        advance(48);
        assertEquals(warning, hud.lines(48));
        advance(12);
        assertFalse(hud.active());
    }

    @Test void doorExpiresAtTheServerTickEvenIfTheReplyArrivedLate() {
        var gauge = read(Source.GAUGE, 350);
        assertEquals(2, gauge.secondsLeft(329));
        assertEquals(1, gauge.secondsLeft(330));
        hud.inspect(gauge);
        hud.advance(349);
        assertTrue(hud.active());
        assertEquals(1, gauge.secondsLeft(349));
        assertTrue(hud.opacity(349, 0) > 0);
        hud.advance(350);
        assertFalse(hud.active());
        assertTrue(gauge.expired(350));
        assertNull(hud.reading());
    }

    @Test void mapAttemptsDoNotRestartOrDisplaceAReadingDuringCooldown() {
        assertTrue(hud.mapDenied());
        advance(20);
        assertFalse(hud.mapDenied());
        advance(28);
        assertFalse(hud.active());
        advance(51);
        hud.inspect(read(Source.POST, 0));
        assertFalse(hud.mapDenied());
        assertNotNull(hud.reading());
        advance(1);
        assertTrue(hud.mapDenied());
        assertTrue(hud.map());
    }

    @Test void handsStayOnTheirSideWithAnUnobstructedCentre() {
        for (int width : new int[]{320, 427, 480, 768, 1920}) {
            int w = ReadingLayout.lineWidth(width) + 12;
            for (boolean right : new boolean[]{true, false}) {
                var box = ReadingLayout.hand(width, 240, w, 37, right);
                if (box == null) box = ReadingLayout.corner(240, 37, true);
                assertTrue(box.x() >= 0 && box.x() + w <= width);
                assertTrue(box.y() >= 0 && box.y() + 37 < 120);
                if (box.pinX() >= 0) assertEquals(right, box.x() > width / 2);
            }
        }
        assertNull(ReadingLayout.hand(320, 240, 190, 27, true));
        assertNull(ReadingLayout.target(320, 240, 160, 27, 160, 120, 26));
        assertNull(ReadingLayout.target(480, 270, 120, 27, 290, 215, 25));
        var centre = ReadingLayout.target(480, 270, 140, 27, 240, 135, 25);
        assertNotNull(centre);
        var adjacent = ReadingLayout.target(480, 270, 140, 27, 239, 135, 25);
        assertEquals(centre.x() - 1, adjacent.x());
    }
}
