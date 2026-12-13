package dev.hekzory.whitehour;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import net.fabricmc.loader.api.FabricLoader;

public final class ConfigFile {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    private ConfigFile() {}

    public static <T> T read(String file, T defaults) {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("whitehour").resolve(file);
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
}
