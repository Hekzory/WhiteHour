package dev.hekzory.whitehour.client;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientPreferencesTest {
    @Test void oldFilesKeepClockTicksAndShowOnlyTheWarning() {
        var prefs = new Gson().fromJson("""
                {"sounds":true,"volume":0.35}
                """, ClientFog.Preferences.class).copy();
        assertTrue(prefs.clockTicking);
        assertFalse(prefs.allPhaseMessages);
        assertEquals(0.35f, prefs.volume);
    }

    @Test void savingWithSoundOffPreservesIndependentPreferences() {
        var gson = new Gson();
        var draft = new ClientFog.Preferences();
        draft.allPhaseMessages = true;
        draft.clockTicking = false;
        draft.sounds = false;
        var saved = draft.copy();
        draft.clockTicking = true;
        draft.allPhaseMessages = false;

        var loaded = gson.fromJson(gson.toJson(saved), ClientFog.Preferences.class).copy();
        assertFalse(loaded.sounds);
        assertTrue(loaded.allPhaseMessages);
        assertFalse(loaded.clockTicking);
    }
}
