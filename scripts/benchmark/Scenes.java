package dev.hekzory.capture;

import com.google.gson.Gson;
import com.terraformersmc.modmenu.ModMenu;
import com.terraformersmc.modmenu.gui.ModsScreen;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.Illusions;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Measures complete frame intervals, excluding settling, screenshots and disk writes. */
public final class Scenes {
    private static final String[] NAMES = {"menu", "ui", "fog", "event", "jade_gauge", "jade_lantern"};
    private static final int FRAMES = Integer.getInteger("capture.frames", 100);
    private static final List<Double> samples = new ArrayList<>();
    private static int scene;
    private static long since, previous;
    private static boolean saving, fallback;
    private static volatile boolean saved;
    private static Screen settings;
    private static Field age;
    private static int heldAge;

    private Scenes() {}

    public static void frame(Minecraft game) {
        try {
            if (scene >= NAMES.length || game.gui.overlay() != null) return;
            if (saving) {
                if (saved) advance(game);
                return;
            }
            if (!ready(game)) {
                previous = since = 0;
                samples.clear();
                return;
            }
            long now = System.nanoTime();
            if (since == 0) {
                since = now;
                if (scene == 3) stageSilhouette();
            }
            if (scene == 3) age.setInt(null, heldAge);
            game.gui.toastManager().clear();
            // Let the clear-weather announcement fade before timing the first Jade view.
            int warmup = scene == 2 || scene == 4 ? 4000 : 2000;
            if (now - since < warmup * 1_000_000L) return;
            if (previous != 0) samples.add((now - previous) / 1e6);
            previous = now;
            if (samples.size() < FRAMES) return;
            String name = NAMES[scene];
            Files.writeString(Path.of(name + ".json"), new Gson().toJson(Map.of("samples", samples, "fallback", fallback)));
            saving = true;
            Screenshot.takeScreenshot(game.gameRenderer.mainRenderTarget(), image -> {
                try (image) {
                    image.writeToFile(Path.of(name + ".png"));
                    saved = true;
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
            });
        } catch (ReflectiveOperationException | IOException error) {
            throw new IllegalStateException("Scene " + scene + " failed", error);
        }
    }

    private static boolean ready(Minecraft game) {
        if (scene == 0) return game.gui.screen() instanceof TitleScreen;
        if (scene == 1) return game.gui.screen() == settings;
        if (game.level == null || game.player == null || game.gui.screen() != null) return false;
        if (scene >= 4) {
            if (game.gui.hud.isHidden()) game.gui.hud.toggle();
            return JadeCapture.rendered(NAMES[scene]) && ClientFog.strength() == 0;
        }
        if (ClientFog.strength() < 0.99) return false;
        if (!game.gui.hud.isHidden()) game.gui.hud.toggle();
        double y = scene == 2 ? 103 : 70;
        return game.player.position().distanceToSqr(0.5, y, 0.5) < 0.01
                && (scene == 2 || ClientFog.exposure() > 0) && game.level.hasChunk(0, 1);
    }

    private static void advance(Minecraft game) {
        System.out.println("Captured " + NAMES[scene]);
        previous = since = 0;
        saved = saving = false;
        samples.clear();
        switch (++scene) {
            case 1 -> {
                var parent = game.gui.screen();
                fallback = !ModMenu.hasConfigScreen("whitehour");
                settings = fallback ? new ModsScreen(parent) : ModMenu.getConfigScreen("whitehour", parent);
                if (settings == null) throw new IllegalStateException("Missing settings");
                game.gui.setScreen(settings);
            }
            case 2 -> {
                var host = "127.0.0.1:" + Integer.getInteger("capture.port");
                ConnectScreen.startConnecting(new TitleScreen(), game, ServerAddress.parseString(host),
                        new ServerData("Capture", host, ServerData.Type.OTHER), false, null);
            }
            case 3, 4, 5 -> { /* The controller moves us to the next camera. */ }
            default -> game.stop();
        }
    }

    // Keep the real short-lived apparition visible for the full measurement, even on a slow GPU.
    private static void stageSilhouette() throws ReflectiveOperationException {
        age = field("time");
        heldAge = age.getInt(null) + 15;
        Illusions.trigger("silhouette");
        if (field("figure").get(null) == null) throw new IllegalStateException("Missing apparition on road");
    }

    private static Field field(String name) throws ReflectiveOperationException {
        var field = Illusions.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
