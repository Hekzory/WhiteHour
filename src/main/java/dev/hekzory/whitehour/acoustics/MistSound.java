package dev.hekzory.whitehour.acoustics;

import dev.hekzory.whitehour.MistPattern;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/** Relative ambience represents the whole landscape. Positional sounds have a clear near field. */
public enum MistSound {
    CLEAR, BIRDS, BACKGROUND, RAIN, ANIMAL, STEP, WORLD;

    public static MistSound classify(Identifier id, SoundSource source, boolean spatial) {
        if (id == null || source == null) return CLEAR;
        switch (source) {
            case AMBIENT, NEUTRAL, BLOCKS, PLAYERS, WEATHER -> {}
            default -> { return CLEAR; }
        }
        String path = id.getPath();
        switch (id.getNamespace()) {
            case "ambientsounds" -> {
                if (path.startsWith("animals.bird") || path.startsWith("animals.seagull")
                        || path.equals("animals.mouring_dove") || path.equals("animals.owl")
                        || path.equals("animals.crow")) return BIRDS;
                if (path.startsWith("weather.rain")) return RAIN;
                if (path.startsWith("animals.") || path.startsWith("wind.") || path.startsWith("water.")) {
                    return BACKGROUND;
                }
                return CLEAR;
            }
            case "presencefootsteps" -> { return spatial ? STEP : CLEAR; }
            case "minecraft" -> {
                if (!spatial || path.startsWith("block.bell.")) return CLEAR;
                return switch (source) {
                    // White Hour replays vanilla sounds as AMBIENT, including remembered actions.
                    case AMBIENT -> path.startsWith("ambient.") ? WORLD : CLEAR;
                    case WEATHER -> path.startsWith("weather.rain") ? RAIN : CLEAR;
                    case NEUTRAL -> ANIMAL;
                    case PLAYERS -> path.endsWith(".step") ? STEP : CLEAR;
                    case BLOCKS -> path.endsWith(".step") ? STEP : WORLD;
                    default -> CLEAR;
                };
            }
            default -> { return CLEAR; }
        }
    }

    /** 0 = full clarity, 1 = distant sounds at the height of the wave. */
    public float damping(float strength, MistPattern pattern, double distance) {
        if (this == CLEAR || strength <= 0) return 0;
        // Dawn chorus fades before the whiteout. Keep a little rain audible even in still air.
        if (this == BIRDS) return smooth(strength * 1.65f);
        float weight = switch (pattern) {
            case NORMAL -> 0.85f;
            case LOW -> 0.73f;
            case WINDY -> 0.92f;
            case DEEP, STILL -> 1;
        };
        float depth = strength * weight;
        float far = smooth((float) ((distance - 3) / 11));
        return depth * switch (this) {
            case BACKGROUND -> pattern == MistPattern.STILL ? 1 : 0.70f;
            case RAIN -> 0.26f + 0.23f * far;
            case ANIMAL -> far;
            case STEP -> 0.76f * far;
            case WORLD -> 0.63f * far;
            default -> 0;
        };
    }

    public float gain(float damping) {
        return 1 - damping * (this == BIRDS ? 1 : 0.78f);
    }

    public static float highFrequencies(float damping) {
        return (1 - 0.84f * damping) * (1 - 0.84f * damping);
    }

    private static float smooth(float fraction) {
        float t = Math.clamp(fraction, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
