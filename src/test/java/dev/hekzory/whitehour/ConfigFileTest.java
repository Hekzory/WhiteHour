package dev.hekzory.whitehour;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ConfigFileTest {
    @Test void existingServersCanControlNamesAndMapsIndependently() {
        var gson = new Gson();
        var legacy = gson.fromJson("""
                {"obscureXaeroMaps":false,"visibilityBlocks":32}
                """, ServerConfig.class);
        assertTrue(legacy.obscurePlayerNames);
        assertFalse(legacy.obscureXaeroMaps);
        assertEquals(32, legacy.visibilityBlocks);

        var namesVisible = gson.fromJson("""
                {"obscurePlayerNames":false}
                """, ServerConfig.class);
        assertFalse(namesVisible.obscurePlayerNames);
        assertTrue(namesVisible.obscureXaeroMaps);
    }

    @Test void savesPreserveUnknownSettings(@TempDir Path temp) throws IOException {
        var path = temp.resolve("whitehour/client.json");
        ConfigFile.write(path, Map.of("quality", 1, "future", Map.of("mode", "auto")));
        ConfigFile.write(path, Map.of("quality", 2, "sounds", false));

        var saved = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        assertEquals(2, saved.get("quality").getAsInt());
        assertFalse(saved.get("sounds").getAsBoolean());
        assertEquals("auto", saved.getAsJsonObject("future").get("mode").getAsString());
    }

    @Test void refusesToReplaceDamagedSettings(@TempDir Path temp) throws IOException {
        var path = temp.resolve("client.json");
        for (String invalid : new String[]{"{", "[]", "null"}) {
            Files.writeString(path, invalid);
            assertThrows(IOException.class, () -> ConfigFile.write(path, Map.of("quality", 1)));
            assertEquals(invalid, Files.readString(path));
        }
    }
}
