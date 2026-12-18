package dev.hekzory.whitehour.acoustics;

import dev.hekzory.whitehour.MistPattern;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import org.junit.jupiter.api.Test;

import static dev.hekzory.whitehour.acoustics.MistSound.*;
import static org.junit.jupiter.api.Assertions.*;

class MistSoundTest {
    @Test void nearSoundsKeepTheirDetailAndDistantSoundsLoseTrebleFirst() {
        for (MistSound kind : new MistSound[]{ANIMAL, STEP, WORLD}) {
            float near = kind.damping(1, MistPattern.DEEP, 3);
            float mid = kind.damping(1, MistPattern.DEEP, 8);
            float far = kind.damping(1, MistPattern.DEEP, 14);
            assertEquals(0, near);
            assertTrue(near < mid && mid < far);
            assertTrue(highFrequencies(mid) < kind.gain(mid));
            assertTrue(kind.gain(far) > 0);
        }
    }

    @Test void everyPatternReleasesCompletelyAndNeverAmplifiesVolume() {
        for (MistSound kind : values()) {
            for (MistPattern pattern : MistPattern.values()) {
                for (int distance = 0; distance <= 32; distance += 2) {
                    float gain = 1;
                    assertEquals(1, kind.gain(kind.damping(0, pattern, distance)));
                    for (int i = 0; i <= 20; i++) {
                        float damping = kind.damping(i / 20f, pattern, distance);
                        assertTrue(kind.gain(damping) >= 0 && kind.gain(damping) <= gain);
                        assertTrue(highFrequencies(damping) >= 0 && highFrequencies(damping) <= 1);
                        gain = kind.gain(damping);
                    }
                }
            }
        }
        assertEquals(1, highFrequencies(0));
    }

    @Test void handleRelativeAmbientSoundsLayersAndSpatialFootsteps() {
        assertEquals(BIRDS, classify(Identifier.parse("ambientsounds:animals.bird-ambience1"), SoundSource.AMBIENT, false));
        assertEquals(BACKGROUND, classify(Identifier.parse("ambientsounds:wind.light-wind"), SoundSource.AMBIENT, false));
        assertEquals(RAIN, classify(Identifier.parse("ambientsounds:weather.rain1"), SoundSource.WEATHER, false));
        assertEquals(0, BIRDS.gain(BIRDS.damping(0.65f, MistPattern.NORMAL, 0)));
        assertTrue(BACKGROUND.damping(1, MistPattern.STILL, 0) > BACKGROUND.damping(1, MistPattern.WINDY, 0));
        assertEquals(STEP, classify(Identifier.parse("presencefootsteps:pf_presence.stone"), SoundSource.PLAYERS, true));
        assertEquals(STEP, classify(Identifier.withDefaultNamespace("block.stone.step"), SoundSource.PLAYERS, true));
        assertEquals(ANIMAL, classify(Identifier.withDefaultNamespace("entity.cow.ambient"), SoundSource.NEUTRAL, true));
    }

    @Test void neverDuckSpeechUiWarningsIllusionsOrUnrelatedMods() {
        for (SoundSource source : new SoundSource[]{SoundSource.VOICE, SoundSource.MASTER, SoundSource.MUSIC,
                SoundSource.RECORDS, SoundSource.UI, SoundSource.HOSTILE}) {
            assertEquals(CLEAR, classify(Identifier.parse("ambientsounds:animals.bird-ambience1"), source, true));
        }
        assertEquals(CLEAR, classify(Identifier.withDefaultNamespace("block.bell.use"), SoundSource.BLOCKS, true));
        assertEquals(CLEAR, classify(Identifier.parse("whitehour:warning_bell"), SoundSource.BLOCKS, true));
        assertEquals(CLEAR, classify(Identifier.withDefaultNamespace("block.wood.step"), SoundSource.AMBIENT, true));
        assertEquals(CLEAR, classify(Identifier.withDefaultNamespace("block.wood.step"), SoundSource.PLAYERS, false));
        assertEquals(CLEAR, classify(Identifier.parse("voicechat:voice"), SoundSource.PLAYERS, true));
        assertEquals(CLEAR, classify(Identifier.withDefaultNamespace("weather.rain"), SoundSource.WEATHER, false));
    }
}
