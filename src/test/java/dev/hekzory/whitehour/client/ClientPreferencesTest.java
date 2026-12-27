package dev.hekzory.whitehour.client;

import com.google.gson.Gson;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientPreferencesTest {
    @Test void oldFilesKeepClockTicksAndShowOnlyTheWarning() {
        var prefs = new Gson().fromJson("""
                {"sounds":true,"volume":0.35}
                """, ClientFog.Preferences.class).copy();
        assertTrue(prefs.clockTicking);
        assertEquals(Map.ofEntries(
                Map.entry("warning", true), Map.entry("whiteout", false),
                Map.entry("retreat", false), Map.entry("clear", false),
                Map.entry("clock", false), Map.entry("gauge", true),
                Map.entry("lantern", false), Map.entry("post", true),
                Map.entry("jadeLantern", true), Map.entry("jadePost", true),
                Map.entry("map", true)), prefs.hints);
        assertEquals(0.35f, prefs.volume);
    }

    @Test void oldAllPhasesSettingIsUsedOnlyForMissingKeys() {
        var gson = new Gson();
        var draft = gson.fromJson("""
                {"allPhaseMessages":true,"hints":{"warning":false,"clear":false,"jadeLantern":false}}
                """, ClientFog.Preferences.class).copy();
        assertFalse(draft.show(Hint.WARNING));
        assertFalse(draft.show(Hint.CLEAR));
        assertTrue(draft.show(Hint.WHITEOUT));
        assertTrue(draft.show(Hint.RETREAT));
        assertFalse(draft.show(Hint.LANTERN));
        assertFalse(draft.show(Hint.JADE_LANTERN));
        assertTrue(draft.show(Hint.JADE_POST));
        var saved = draft.copy();
        draft.hints.put("jadeLantern", true);
        var loaded = gson.fromJson(gson.toJson(saved), ClientFog.Preferences.class).copy();
        assertFalse(loaded.show(Hint.JADE_LANTERN));
        assertTrue(loaded.show(Hint.RETREAT));
    }

    @Test void savingWithSoundOffPreservesIndependentPreferences() {
        var gson = new Gson();
        var draft = new ClientFog.Preferences();
        draft.hints.put("whiteout", true);
        draft.clockTicking = false;
        draft.sounds = false;
        var saved = draft.copy();
        draft.clockTicking = true;
        draft.hints.put("whiteout", false);

        var loaded = gson.fromJson(gson.toJson(saved), ClientFog.Preferences.class).copy();
        assertFalse(loaded.sounds);
        assertTrue(loaded.show(Hint.WHITEOUT));
        assertFalse(loaded.clockTicking);
    }
}
