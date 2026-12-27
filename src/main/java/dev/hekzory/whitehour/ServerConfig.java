package dev.hekzory.whitehour;

import java.util.List;
import net.minecraft.resources.Identifier;

/** Timings use seconds of active game time. Geometry initializes new saves only. */
public final class ServerConfig {
    public int clearSeconds = 3840;
    public int warningSeconds = 120;
    public int whiteoutSeconds = 720;
    public int retreatSeconds = 120;
    public int ceiling = 96;
    public int denseBelow = 72;
    public int visibilityBlocks = 50;
    public List<String> dimensions = List.of("minecraft:overworld");
    public int disorientationSeconds = 240;
    public int intervalSeconds = 45;
    public boolean silhouettes = true;
    public int shelterRecoverySeconds = 45;
    public int lanternRecoverySeconds = 30;
    public int highlandRecoverySeconds = 15;
    public int loginGraceSeconds = 30;
    public int lanternRadius = 12;
    public int preparationSeconds = 60;
    public int doorGraceSeconds = 5;
    public int penetrationDepth = 12;
    public boolean cartographerDrawings = false;
    public boolean obscureXaeroMaps = true;
    public boolean obscurePlayerNames = true;

    public void validate() {
        for (int seconds : new int[]{clearSeconds, warningSeconds, whiteoutSeconds, retreatSeconds,
                disorientationSeconds, shelterRecoverySeconds, lanternRecoverySeconds, highlandRecoverySeconds}) {
            range("duration in seconds", seconds, 1, 86400);
        }
        range("ceiling", ceiling, -2030, 2031);
        range("denseBelow", denseBelow, -2031, ceiling - 1);
        range("visibilityBlocks", visibilityBlocks, 12, 96);
        range("intervalSeconds", intervalSeconds, 5, 600);
        range("loginGraceSeconds", loginGraceSeconds, 0, 600);
        range("lanternRadius", lanternRadius, 1, 32);
        range("preparationSeconds", preparationSeconds, 0, 86400);
        range("doorGraceSeconds", doorGraceSeconds, 0, 60);
        range("penetrationDepth", penetrationDepth, 1, 24);
        if (dimensions == null) throw new IllegalArgumentException("dimensions must be a list of dimension IDs");
        for (int i = 0; i < dimensions.size(); i++) {
            String name = dimensions.get(i);
            Identifier id = name == null ? null : Identifier.tryParse(name);
            // Identifier accepts implicit namespaces, but enabled() compares the full saved string.
            if (id == null || id.getPath().isEmpty() || !name.equals(id.toString())) {
                throw new IllegalArgumentException("dimensions[" + i + "] must be a full namespace:path ID");
            }
        }
    }

    private static void range(String field, int n, int min, int max) {
        if (n < min || n > max) throw new IllegalArgumentException(field + " must be in " + min + ".." + max);
    }
}
