package dev.hekzory.whitehour.journal;

import java.util.Locale;
import net.minecraft.util.StringRepresentable;

public enum Observation implements StringRepresentable {
    BELL(Page.BELL), RETREAT(Page.BELL), DOOR(Page.DOOR), BREACH(Page.DOOR), HEIGHT(Page.HEIGHT),
    WISP(Page.WISP), SIGNAL(Page.WISP), STEPS(Page.STEPS), PASSERBY(Page.STEPS),
    FIGURE(Page.FIGURE), PAIR(Page.FIGURE);

    private final Page page;

    Observation(Page page) { this.page = page; }

    public Page page() { return page; }

    @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
}
