package dev.hekzory.whitehour;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import net.fabricmc.loader.api.FabricLoader;

public final class ConfigFile {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    private ConfigFile() {}

    private static Path path(String file) {
        return FabricLoader.getInstance().getConfigDir().resolve("whitehour").resolve(file);
    }

    public static <T> T read(String file, T defaults) {
        Path path = path(file);
        try {
            return load(path, defaults);
        } catch (IOException | JsonParseException e) {
            throw new IllegalArgumentException("Cannot read " + path + " (" + e.getMessage() + ")", e);
        }
    }

    private static <T> T load(Path path, T defaults) throws IOException {
        if (Files.notExists(path)) {
            Files.createDirectories(path.getParent());
            Files.writeString(path, JSON.toJson(defaults) + "\n", StandardOpenOption.CREATE_NEW);
            return defaults;
        }
        @SuppressWarnings("unchecked")
        T parsed = (T) JSON.fromJson(Files.readString(path), defaults.getClass());
        if (parsed == null) throw new JsonParseException("Empty configuration");
        return parsed;
    }

    public record ClientLoad<T>(T settings, Path backup, Exception error) {
        public boolean unavailable() { return error instanceof IOException; }
    }

    public static <T> ClientLoad<T> readClient(T defaults) {
        Path path = path("client.json");
        var result = readClient(path, defaults);
        if (result.backup != null) {
            LogUtils.getLogger().warn("Saved damaged White Hour settings to {}", result.backup, result.error);
        }
        if (result.unavailable()) {
            LogUtils.getLogger().error("Cannot access {}. Using default White Hour settings", path, result.error);
        }
        return result;
    }

    static <T> ClientLoad<T> readClient(Path path, T defaults) {
        Path backup = null;
        try {
            try {
                return new ClientLoad<>(load(path, defaults), null, null);
            } catch (JsonParseException malformed) {
                // Never move a file just because it could not be read. Keep earlier backups, too.
                String name = path.getFileName() + ".bad";
                Path target = path.resolveSibling(name);
                for (int n = 1; Files.exists(target); n++) target = path.resolveSibling(name + "." + n);
                backup = Files.move(path, target);
                Files.writeString(path, JSON.toJson(defaults) + "\n", StandardOpenOption.CREATE_NEW);
                return new ClientLoad<>(defaults, backup, malformed);
            }
        } catch (IOException e) {
            return new ClientLoad<>(defaults, backup, e);
        }
    }

    public static void write(String file, Object settings) throws IOException {
        write(path(file), settings);
    }

    /** Keep unknown keys when an older client edits settings created by a newer version. */
    static void write(Path path, Object settings) throws IOException {
        JsonObject merged = new JsonObject();
        if (!Files.notExists(path)) {
            try {
                merged = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            } catch (JsonParseException | IllegalStateException e) {
                throw new IOException("Cannot update " + path, e);
            }
        }
        merged.asMap().putAll(JSON.toJsonTree(settings).getAsJsonObject().asMap());
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(merged) + "\n");
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
