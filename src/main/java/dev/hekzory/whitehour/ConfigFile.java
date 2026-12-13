package dev.hekzory.whitehour;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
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
            if (Files.notExists(path)) {
                Files.createDirectories(path.getParent());
                Files.writeString(path, JSON.toJson(defaults) + "\n", StandardOpenOption.CREATE_NEW);
                return defaults;
            }
            @SuppressWarnings("unchecked")
            T parsed = (T) JSON.fromJson(Files.readString(path), defaults.getClass());
            if (parsed == null) throw new IllegalArgumentException("Empty configuration: " + file);
            return parsed;
        } catch (IOException | JsonParseException e) {
            throw new IllegalArgumentException("Cannot read " + path + " (" + e.getMessage() + ")", e);
        }
    }

    public static void write(String file, Object settings) throws IOException {
        write(path(file), settings);
    }

    /** Keep unknown keys when an older client edits settings created by a newer version. */
    static void write(Path path, Object settings) throws IOException {
        JsonObject merged = new JsonObject();
        if (Files.exists(path)) {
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
