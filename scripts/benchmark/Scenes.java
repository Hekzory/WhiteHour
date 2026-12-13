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
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;

/** Measures complete frame intervals, excluding settling, screenshots and disk writes. */
public final class Scenes {
    private static final String[] NAMES = {"menu", "ui", "fog", "event", "passerby", "echo",
            "jade_gauge", "jade_lantern", "hands_gauge", "hands_clock", "lantern_front", "lantern_side"};
    private static final boolean BASELINE = Boolean.getBoolean("capture.baseline");
    private static final int FRAMES = Integer.getInteger("capture.frames", 100);
    private static final List<Double> samples = new ArrayList<>();
    private static int scene;
    private static long since, previous;
    private static boolean saving, fallback;
    private static volatile boolean saved;
    private static Screen settings;
    private static Field age;
    private static int heldAge;
    private static boolean portraitReady;

    private Scenes() {}

    public static void frame(Minecraft game) {
        try {
            if (scene >= NAMES.length || game.gui.overlay() != null) return;
            if (saving) {
                if (saved) advance(game);
                return;
            }
            String name = NAMES[scene];
            if (!ready(game, name)) {
                previous = since = 0;
                samples.clear();
                return;
            }
            long now = System.nanoTime();
            if (since == 0) {
                since = now;
                if (name.equals("event") || name.equals("passerby")) stageEncounter(name);
            }
            game.gui.toastManager().clear();
            // Let phase announcements and item name overlays fade before timing.
            int warmup = name.equals("fog") || name.equals("jade_gauge") || name.startsWith("hands_") ? 4000 : 2000;
            if (now - since < warmup * 1_000_000L) return;
            if (previous != 0) samples.add((now - previous) / 1e6);
            previous = now;
            if (samples.size() < FRAMES) return;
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

    private static boolean ready(Minecraft game, String name) {
        if (name.equals("menu")) return game.gui.screen() instanceof TitleScreen;
        if (name.equals("ui")) return game.gui.screen() == settings;
        if (game.level == null || game.player == null || game.gui.screen() != null) return false;
        boolean hide = !name.startsWith("jade_") && !name.startsWith("hands_");
        if (game.gui.hud.isHidden() != hide) game.gui.hud.toggle();
        if (name.startsWith("jade_")) return JadeCapture.rendered(name) && ClientFog.strength() == 0;

        var player = game.player;
        if (name.startsWith("hands_") || name.startsWith("lantern_")) {
            boolean portrait = name.startsWith("lantern_");
            if (player.position().distanceToSqr(0.5, 70, portrait ? 11.5 : 6.5) > 0.01) return false;
            String main = name.equals("hands_clock") ? "mist_clock" : "ward_lantern";
            String off = name.equals("hands_gauge") || name.equals("lantern_side") ? "gauge_post" : "ward_lantern";
            return (!portrait || portraitReady)
                    && BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString().equals("whitehour:" + main)
                    && BuiltInRegistries.ITEM.getKey(player.getOffhandItem().getItem()).toString().equals("whitehour:" + off);
        }
        if (ClientFog.strength() < 0.99) return false;
        if (!game.level.hasChunk(0, 1)) return false;
        if (name.equals("fog")) return player.position().distanceToSqr(0.5, 103, 0.5) < 0.01;
        if (ClientFog.exposure() <= 0 || player.position().distanceToSqr(0.5, 70, 0.5) >= 0.01) return false;
        return switch (name) {
            case "event" -> player.getXRot() == 5;
            case "passerby" -> player.getXRot() == 13;
            case "echo" -> player.getXRot() == 19;
            default -> throw new IllegalStateException(name);
        };
    }

    private static void advance(Minecraft game) throws ReflectiveOperationException, IOException {
        System.out.println("Captured " + NAMES[scene]);
        previous = since = 0;
        saved = saving = portraitReady = false;
        samples.clear();
        if (++scene == NAMES.length) {
            game.stop();
            return;
        }
        age = null;
        switch (NAMES[scene]) {
            case "ui" -> {
                var parent = game.gui.screen();
                fallback = !ModMenu.hasConfigScreen("whitehour");
                settings = fallback ? new ModsScreen(parent) : ModMenu.getConfigScreen("whitehour", parent);
                if (settings == null) throw new IllegalStateException("Missing settings");
                game.gui.setScreen(settings);
            }
            case "fog" -> {
                var host = "127.0.0.1:" + Integer.getInteger("capture.port");
                ConnectScreen.startConnecting(new TitleScreen(), game, ServerAddress.parseString(host),
                        new ServerData("Capture", host, ServerData.Type.OTHER), false, null);
            }
            case "passerby" -> {
                Illusions.clear();
                game.options.fov().set(42);
            }
            case "echo" -> {
                Illusions.clear();
                game.options.fov().set(70);
                EchoCapture.capture(game, BASELINE);
            }
            case "lantern_front" -> {
                game.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                game.options.fov().set(32);
            }
            default -> { /* The controller moves us to the next camera. */ }
        }
    }

    // Keep each real short-lived event visible, even on a slow GPU.
    private static void stageEncounter(String name) throws ReflectiveOperationException {
        boolean passerby = name.equals("passerby");
        Field active;
        try {
            active = field(passerby ? "passerby" : "figure");
        } catch (NoSuchFieldException missing) {
            if (passerby && BASELINE) return; // Alpha.3 shows just the road.
            throw missing;
        }
        if (passerby) ((RandomSource) field("RANDOM").get(null)).setSeed(681);
        age = field("time");
        heldAge = age.getInt(null) + (passerby ? 23 : 15);
        Illusions.trigger(passerby ? "passerby" : "silhouette");
        if (active.get(null) == null) throw new IllegalStateException("Missing encounter " + name);
    }

    public static void prepareRender(LevelRenderState level) {
        if (age != null) {
            try {
                age.setInt(null, heldAge);
            } catch (IllegalAccessException error) {
                throw new IllegalStateException(error);
            }
        }
        if (scene >= NAMES.length || !NAMES[scene].startsWith("lantern_")) return;
        portraitReady = false;
        for (var entity : level.entityRenderStates) {
            if (!(entity instanceof AvatarRenderState avatar)) continue;
            avatar.bodyRot = NAMES[scene].equals("lantern_side") ? 136 : 180;
            avatar.yRot = avatar.xRot = 0;
            avatar.ageInTicks = 20;
            avatar.walkAnimationPos = avatar.walkAnimationSpeed = avatar.swingAnimation = 0;
            var camera = level.cameraRenderState;
            camera.pos = camera.pos.add(0, -0.67, 0);
            camera.blockPos = BlockPos.containing(camera.pos);
            portraitReady = !avatar.rightHandItemStack.isEmpty() && !avatar.leftHandItemStack.isEmpty();
            return;
        }
    }

    private static Field field(String name) throws ReflectiveOperationException {
        var field = Illusions.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
