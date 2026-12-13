package dev.hekzory.whitehour;

import java.util.Locale;

public enum Phase {
    CLEAR, WARNING, WHITEOUT, RETREAT;

    public String id() { return name().toLowerCase(Locale.ROOT); }

    public int ticks(ServerConfig config) {
        return 20 * switch (this) {
            case CLEAR -> config.clearSeconds;
            case WARNING -> config.warningSeconds;
            case WHITEOUT -> config.whiteoutSeconds;
            case RETREAT -> config.retreatSeconds;
        };
    }

    public Phase next() {
        return switch (this) {
            case CLEAR -> WARNING;
            case WARNING -> WHITEOUT;
            case WHITEOUT -> RETREAT;
            case RETREAT -> CLEAR;
        };
    }
}
