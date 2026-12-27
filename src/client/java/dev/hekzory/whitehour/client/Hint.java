package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.InstrumentReading.Source;
import dev.hekzory.whitehour.Phase;

/** Stable client.json keys, also used by the settings screen. */
public enum Hint {
    WARNING("warning"), WHITEOUT("whiteout"), RETREAT("retreat"), CLEAR("clear"),
    CLOCK("clock"), GAUGE("gauge"), LANTERN("lantern"), POST("post"),
    MAP("map"), JADE_LANTERN("jadeLantern"), JADE_POST("jadePost");

    final String key;

    Hint(String key) {
        this.key = key;
    }

    boolean defaultValue(boolean allPhaseMessages) {
        return switch (this) {
            case WHITEOUT, RETREAT, CLEAR -> allPhaseMessages;
            case CLOCK, LANTERN -> false;
            default -> true;
        };
    }

    static Hint phase(Phase phase) {
        return switch (phase) {
            case WARNING -> WARNING;
            case WHITEOUT -> WHITEOUT;
            case RETREAT -> RETREAT;
            case CLEAR -> CLEAR;
        };
    }

    static Hint reading(Source source) {
        return switch (source) {
            case CLOCK -> CLOCK;
            case GAUGE -> GAUGE;
            case LANTERN -> LANTERN;
            case POST -> POST;
        };
    }
}
