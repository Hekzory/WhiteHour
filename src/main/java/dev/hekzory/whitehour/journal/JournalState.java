package dev.hekzory.whitehour.journal;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.StringRepresentable;

/** Observations stay in discovery order. Bookmarks hold the most recent page of each section, newest first. */
public record JournalState(List<Observation> observations, List<Page> items, List<Page> readPages, List<Page> bookmarks) {
    public static final JournalState EMPTY = new JournalState(List.of(), List.of(), List.of(), List.of());
    private static final Codec<Page> PAGE = StringRepresentable.fromEnum(Page::values);
    static final Codec<JournalState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            StringRepresentable.fromEnum(Observation::values).listOf(0, Observation.values().length)
                    .fieldOf("observations").forGetter(JournalState::observations),
            PAGE.listOf(0, Page.values().length).fieldOf("items").forGetter(JournalState::items),
            PAGE.listOf(0, Page.values().length).fieldOf("read").forGetter(JournalState::readPages),
            PAGE.listOf(0, Section.values().length).fieldOf("bookmarks").forGetter(JournalState::bookmarks)
    ).apply(instance, JournalState::new));

    public JournalState {
        observations = List.copyOf(observations);
        items = List.copyOf(items);
        readPages = List.copyOf(readPages);
        bookmarks = List.copyOf(bookmarks);
    }

    public boolean has(Observation fact) { return observations.contains(fact); }

    public List<Page> pages(Section section) {
        if (section == Section.ITEMS) return items;
        // Signalling on its own says nothing about the existence or order of the lights.
        return observations.stream().filter(o -> o != Observation.SIGNAL).map(Observation::page)
                .filter(page -> page.section() == section).distinct().toList();
    }

    public Page current() {
        if (!bookmarks.isEmpty()) return bookmarks.getFirst();
        if (!items.isEmpty()) return items.getFirst();
        return observations.stream().filter(o -> o != Observation.SIGNAL).map(Observation::page).findFirst().orElse(null);
    }

    public Page last(Section section) {
        for (var page : bookmarks) if (page.section() == section) return page;
        return pages(section).stream().findFirst().orElse(null);
    }

    public Page returnTo() {
        for (var page : bookmarks) if (page.section() != Section.ITEMS) return page;
        return null;
    }

    public boolean unread(Page page) {
        return !readPages.contains(page) && revision(page) > 0;
    }

    // Facts are only added. A page gains one revision per fact, whichever came first.
    int revision(Page page) {
        if (page.section() == Section.ITEMS) return items.contains(page) ? 1 : 0;
        if (page == Page.WISP && !has(Observation.WISP)) return 0;
        int count = 0;
        for (var fact : observations) if (fact.page() == page) count++;
        return count;
    }

    JournalState observe(Observation fact) {
        if (has(fact)) return this;
        var facts = new ArrayList<>(observations);
        if (fact == Observation.PAIR && !has(Observation.FIGURE)) facts.add(Observation.FIGURE);
        facts.add(fact);
        var read = new ArrayList<>(readPages);
        read.remove(fact.page());
        return new JournalState(facts, items, read, bookmarks);
    }

    JournalState withItems(List<Page> known) {
        if (items.equals(known)) return this;
        var read = new ArrayList<>(readPages);
        var marked = new ArrayList<>(bookmarks);
        for (var item : items) {
            if (!known.contains(item)) {
                read.remove(item);
                marked.remove(item);
            }
        }
        return new JournalState(observations, known, read, marked);
    }

    public JournalState read(Page page) {
        if (revision(page) == 0 || (page == current() && readPages.contains(page))) return this;
        var marked = new ArrayList<>(bookmarks);
        marked.removeIf(p -> p.section() == page.section());
        marked.addFirst(page);
        var read = new ArrayList<>(readPages);
        if (!read.contains(page)) read.add(page);
        return new JournalState(observations, items, read, marked);
    }
}
