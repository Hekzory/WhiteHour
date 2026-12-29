package dev.hekzory.whitehour.journal;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JournalStateTest {
    @Test void aSignalAloneRevealsNothingAndDoesNotMoveTheLaterLightUpTheList() {
        var signal = JournalState.EMPTY.observe(Observation.SIGNAL);
        assertNull(signal.current());
        assertNull(signal.last(Section.ENCOUNTERS));
        assertFalse(signal.unread(Page.WISP));
        assertSame(signal, signal.read(Page.WISP));
        var state = signal.observe(Observation.STEPS).observe(Observation.WISP);
        assertEquals(List.of(Page.STEPS, Page.WISP), state.pages(Section.ENCOUNTERS));
        assertTrue(state.has(Observation.SIGNAL));
        assertTrue(state.unread(Page.WISP));
        assertSame(state, state.observe(Observation.SIGNAL));
    }

    @Test void theSecondHalfCanComeFirstWithoutRevealingTheOtherHalf() {
        for (var first : List.of(Observation.RETREAT, Observation.BREACH, Observation.PASSERBY)) {
            var second = switch (first) {
                case RETREAT -> Observation.BELL;
                case BREACH -> Observation.DOOR;
                default -> Observation.STEPS;
            };
            var page = first.page();
            var state = JournalState.EMPTY.observe(first).read(page);
            assertEquals(page, state.current());
            assertFalse(state.has(second));
            assertFalse(state.unread(page));
            state = state.observe(second);
            assertTrue(state.unread(page));
            assertEquals(List.of(page), state.pages(page.section()));
            assertSame(state, state.observe(first));
        }
    }

    @Test void aPairIncludesTheFirstSightingAndNeverCreatesADuplicatePage() {
        var pair = JournalState.EMPTY.observe(Observation.PAIR);
        assertTrue(pair.has(Observation.FIGURE));
        assertTrue(pair.has(Observation.PAIR));
        assertEquals(List.of(Page.FIGURE), pair.pages(Section.ENCOUNTERS));
        assertSame(pair, pair.observe(Observation.FIGURE));
        var earlier = JournalState.EMPTY.observe(Observation.FIGURE).read(Page.FIGURE);
        assertFalse(earlier.has(Observation.PAIR));
        var updated = earlier.observe(Observation.PAIR);
        assertEquals(pair.observations(), updated.observations());
        assertEquals(List.of(Page.FIGURE), updated.pages(Section.ENCOUNTERS));
        assertEquals(earlier.bookmarks(), updated.bookmarks());
        assertTrue(updated.unread(Page.FIGURE));
    }

    @Test void earlierEncountersAndIndependentBookmarksSurviveASave() {
        var state = JournalState.EMPTY.observe(Observation.HEIGHT).observe(Observation.BELL)
                .observe(Observation.WISP).observe(Observation.STEPS)
                .withItems(List.of(Page.LANTERN, Page.CLOCK))
                .read(Page.BELL).read(Page.WISP).read(Page.LANTERN).read(Page.CLOCK)
                .observe(Observation.SIGNAL);
        var saved = JournalState.CODEC.encodeStart(JsonOps.INSTANCE, state).getOrThrow();
        var loaded = JournalState.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(state, loaded);
        assertEquals(Page.CLOCK, loaded.current());
        assertEquals(Page.CLOCK, loaded.last(Section.ITEMS));
        assertEquals(Page.BELL, loaded.last(Section.MIST));
        assertEquals(Page.WISP, loaded.last(Section.ENCOUNTERS));
        assertEquals(Page.WISP, loaded.returnTo());
        assertTrue(loaded.unread(Page.WISP));
        assertFalse(loaded.unread(Page.LANTERN));
        assertTrue(loaded.unread(Page.HEIGHT));
        assertEquals(List.of(Page.WISP, Page.STEPS), loaded.pages(Section.ENCOUNTERS));
        assertNull(JournalState.EMPTY.current());
    }

    @Test void revokedRecipesCannotBeReopenedThroughAnOldBookmarkOrPacket() {
        var state = JournalState.EMPTY.observe(Observation.DOOR).read(Page.DOOR)
                .withItems(List.of(Page.LANTERN, Page.CLOCK)).read(Page.CLOCK);
        var stale = new JournalRead(Page.CLOCK, state);
        var revoked = state.withItems(List.of(Page.LANTERN));
        assertEquals(Page.DOOR, revoked.current());
        assertEquals(Page.LANTERN, revoked.last(Section.ITEMS));
        assertSame(revoked, stale.apply(revoked));
        assertSame(revoked, new JournalRead(Page.GAUGE, 1).apply(revoked));
        assertTrue(revoked.withItems(state.items()).unread(Page.CLOCK));
    }

    @Test void serverReadAcknowledgesOnlyTheDisplayedRevision() {
        var shown = JournalState.EMPTY.observe(Observation.WISP);
        var read = new JournalRead(Page.WISP, shown);
        var next = shown.observe(Observation.SIGNAL);
        assertSame(next, read.apply(next));
        assertTrue(next.unread(Page.WISP));
        assertFalse(new JournalRead(Page.WISP, next).apply(next).unread(Page.WISP));
        assertSame(shown, new JournalRead(Page.STEPS, 0).apply(shown));
        assertSame(shown, new JournalRead(Page.STEPS, 1).apply(shown));
    }

    @Test void snapshotsCarryServerSettingsAndVanillaDisplayIds() {
        var state = JournalState.EMPTY.observe(Observation.DOOR)
                .withItems(List.of(Page.LANTERN, Page.CLOCK)).read(Page.CLOCK);
        var open = new JournalOpen(state, 27, 0, 1854, -1, 7);
        var read = new JournalRead(Page.DOOR, state);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            JournalOpen.CODEC.encode(buf, open);
            JournalRead.CODEC.encode(buf, read);
            var decoded = JournalOpen.CODEC.decode(buf);
            assertEquals(open, decoded);
            assertEquals(1854, decoded.displayId(Page.LANTERN));
            assertEquals(-1, decoded.displayId(Page.GAUGE));
            assertEquals(7, decoded.displayId(Page.CLOCK));
            assertEquals(-1, decoded.displayId(Page.DOOR));
            assertEquals(read, JournalRead.CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }
}
