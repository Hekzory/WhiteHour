package dev.hekzory.whitehour;

import java.util.Locale;
import net.minecraft.util.StringRepresentable;

/** The server selects one pattern for the whole wave, including warning and retreat. */
public enum MistPattern implements StringRepresentable {
    NORMAL, LOW, WINDY, STILL, DEEP;

    static final int MAX_WIND_SEED = 0xffff;

    @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

    static MistPattern fromPercentile(int roll) {
        if (roll < 0 || roll >= 100) throw new IllegalArgumentException("Expected a percentile in 0..99");
        if (roll < 45) return NORMAL;
        if (roll < 65) return LOW;
        if (roll < 80) return WINDY;
        if (roll < 90) return STILL;
        return DEEP;
    }

    int intervalTicks(int seconds) {
        return seconds * switch (this) {
            case STILL -> 30; // 1.5 times the usual delay
            case DEEP -> 16;  // 0.8 times the usual delay
            default -> 20;
        };
    }
}
