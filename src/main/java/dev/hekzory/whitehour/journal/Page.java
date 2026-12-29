package dev.hekzory.whitehour.journal;

import dev.hekzory.whitehour.knowledge.Discovery;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;

public enum Page implements StringRepresentable {
    LANTERN(Discovery.LANTERN), GAUGE(Discovery.GAUGE), CLOCK(Discovery.CLOCK),
    BELL(Section.MIST), DOOR(Section.MIST), HEIGHT(Section.MIST),
    WISP(Section.ENCOUNTERS), STEPS(Section.ENCOUNTERS), FIGURE(Section.ENCOUNTERS);

    private final Section section;
    private final Discovery instrument;

    Page(Section section) {
        this.section = section;
        instrument = null;
    }

    Page(Discovery instrument) {
        section = Section.ITEMS;
        this.instrument = instrument;
    }

    public Section section() { return section; }
    Discovery instrument() { return instrument; }

    @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
}
