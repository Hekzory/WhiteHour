package dev.hekzory.whitehour;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ConfigFileTest {
    @Test void dimensionsNeedBothPartsOfTheIdentifier() {
        var config = new ServerConfig();
        config.dimensions = List.of();
        assertDoesNotThrow(config::validate);
        config.dimensions = List.of("minecraft:overworld", "addon:deep/hollow");
        assertDoesNotThrow(config::validate);
        for (var invalid : new String[]{"overworld", ":overworld", "minecraft:", ":", "UPPER:path", "", null}) {
            config.dimensions = Arrays.asList("minecraft:overworld", invalid);
            var error = assertThrows(IllegalArgumentException.class, config::validate);
            assertTrue(error.getMessage().contains("dimensions[1]"));
        }
    }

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

    private static class Preferences {
        int quality = 1;
    }

    @Test void clientPreservesEachDamagedFileAndCanSaveAgain(@TempDir Path temp) throws IOException {
        var path = temp.resolve("client.json");
        for (String invalid : new String[]{"", "{\"quality\":", "[]", "null", "{\"quality\":{}}"}) {
            Files.writeString(path, invalid);
            var load = ConfigFile.readClient(path, new Preferences());
            assertFalse(load.unavailable());
            assertEquals(invalid, Files.readString(load.backup()));
            assertEquals(1, load.settings().quality);
            assertEquals(1, JsonParser.parseString(Files.readString(path)).getAsJsonObject().get("quality").getAsInt());
            load.settings().quality = 2;
            ConfigFile.write(path, load.settings());
            var saved = ConfigFile.readClient(path, new Preferences());
            assertNull(saved.backup());
            assertEquals(2, saved.settings().quality);
        }
        assertEquals("", Files.readString(temp.resolve("client.json.bad")));
    }

    @Test void clientLeavesInaccessiblePathsAlone(@TempDir Path temp) throws IOException {
        var path = Files.createDirectory(temp.resolve("client.json"));
        var load = ConfigFile.readClient(path, new Preferences());
        assertTrue(load.unavailable());
        assertNull(load.backup());
        assertEquals(1, load.settings().quality);
        assertTrue(Files.isDirectory(path));
        assertThrows(IOException.class, () -> ConfigFile.write(path, load.settings()));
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
