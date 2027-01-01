package dev.hekzory.capture;

import com.google.gson.Gson;
import com.terraformersmc.modmenu.ModMenu;
import com.terraformersmc.modmenu.gui.ModsScreen;
import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.illusion.Illusions;
import dev.hekzory.whitehour.render.LanternPose;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

/** Measures complete frame intervals, excluding settling, screenshots and disk writes. */
public final class Scenes {
    private static final String[] NAMES = {"menu", "ui", "fog", "event", "wisp", "passerby", "echo",
            "jade_gauge", "post_reading", "jade_lantern", "lantern_reading", "compact_reading",
            "hands_gauge", "hands_reading",
            "hands_clock", "clock_reading", "clock_warning", "clock_tooltip", "gauge_tooltip", "lantern_tooltip",
            "lantern_front", "lantern_side",
            "bridge", "forest", "ward", "ward_gauge", "shelter", "shelter_window", "breach", "ceiling", "ceiling_high", "water",
            "mist_warning", "transition", "transition_peak", "wind", "wind_1", "wind_2", "companion",
            "companion_signal", "companion_safe", "shore"};
    private static final Set<String> HUD = Set.of("hands_reading", "post_reading", "lantern_reading",
            "compact_reading", "clock_reading", "clock_warning", "mist_warning");
    private static final Set<String> STILLS = Set.of(
            "wisp", "ward_gauge", "shelter_window", "ceiling_high", "transition_peak", "wind_1", "wind_2",
            "companion_signal", "companion_safe", "shore");
    private static final boolean HIDDEN_NAMES = Boolean.getBoolean("capture.hiddenNames");
    private static final boolean BASELINE = Boolean.getBoolean("capture.baseline");
    private static final int FRAMES = Integer.getInteger("capture.frames", 100);
    private static final List<Double> samples = new ArrayList<>();
    private static int scene;
    private static int settled;
    private static int readyTick;
    private static long since, previous;
    private static boolean saving, fallback;
    private static volatile boolean saved;
    private static Screen settings;
    private static Field age;
    private static int heldAge;
    private static final boolean LEGACY_HUD = Boolean.getBoolean("capture.legacyHud");
    private static int readingTick;
    private static boolean checkClock;
    private static boolean hudDrawn;
    private static TooltipCapture inventory;
    private static boolean portraitReady;
    private static boolean companionReady;

    private Scenes() {}

    public static void frame(Minecraft game) {
        try {
            if (game.gui.overlay() != null) return;
            if (scene >= NAMES.length) {
                Motion.frame(game);
                return;
            }
            if (saving) {
                if (saved) advance(game);
                return;
            }
            String name = NAMES[scene];
            boolean ready = ready(game, name);
            hudDrawn = false;
            if (!ready) {
                previous = since = 0;
                samples.clear();
                return;
            }
            long now = System.nanoTime();
            if (since == 0) {
                settled = 0;
                since = now;
                readyTick = game.player == null ? 0 : game.player.tickCount;
                // The ready lantern also spawns a ring of dust with random lifetimes
                // longer than the HUD. Clear it before the next rendered frame.
                if (name.equals("lantern_reading")) game.particleEngine.clearParticles();
                if (name.equals("event") || name.equals("wisp") || name.equals("passerby")) stageEncounter(name);
            }
            game.gui.toastManager().clear();
            // Let phase announcements and item name overlays fade before timing.
            int warmup = name.equals("fog") || name.equals("jade_gauge") || name.startsWith("hands_")
                    || name.startsWith("ward") || name.startsWith("companion") ? 4000 : 2000;
            // Software Vulkan may spend most of a wall-clock warm-up compiling
            // the first frame. Let new section meshes reach the GPU before timing.
            // A short HUD answer reuses an already rendered camera. Rebuilding
            // distant sections during a phase change must not block that answer.
            if (previous == 0 && game.level != null && !HUD.contains(name)
                    && !game.levelRenderer.hasRenderedAllSections()) {
                settled = 0;
                return;
            }
            // Keep the same pose. Sample the answer after its fade-in and before either HUD fades out.
            boolean ui = HUD.contains(name) || name.endsWith("_tooltip");
            if (HUD.contains(name)) {
                if (game.player.tickCount < readingTick || ++settled < 3) return;
            } else if (name.endsWith("_tooltip") || (STILLS.contains(name) && !name.equals("ward_gauge"))) {
                // Extra views have no timed samples. Wait for the camera's
                // terrain refresh or light update after the state check.
                // The gauge still needs the normal item name fade.
                int ticks = switch (name) {
                    case "shelter_window", "ceiling_high", "shore" -> 8;
                    case "wisp", "companion_signal", "companion_safe", "transition_peak" -> 2;
                    default -> 0; // Only the shader clock or the selected slot changes.
                };
                if (++settled < 3 || game.player.tickCount - readyTick < ticks) return;
            } else if (++settled < 20 || now - since < warmup * 1_000_000L) return;
            if (!ui && !STILLS.contains(name)) {
                if (previous == 0) {
                    RenderTimer.FOG.start();
                    RenderTimer.FRAME.start();
                } else samples.add((now - previous) / 1e6);
                previous = now;
                if (samples.size() < FRAMES) return;
                Files.writeString(Path.of(name + ".json"),
                        new Gson().toJson(Map.of("samples", samples, "fallback", fallback, "fogGpuMs", RenderTimer.FOG.finish(),
                                "frameGpuMs", RenderTimer.FRAME.finish(), "renderMs", RenderTimer.FRAME.renderTimes(),
                                "terrain", terrain())));
            }
            saving = true;
            Screenshot.takeScreenshot(game.gameRenderer.mainRenderTarget(), image -> {
                try (image) {
                    var part = Path.of(name + ".png.part");
                    image.writeToFile(part);
                    Files.move(part, Path.of(name + ".png"));
                    saved = true;
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
            });
        } catch (ReflectiveOperationException | IOException error) {
            throw new IllegalStateException("Scene " + scene + " failed", error);
        }
    }

    // The base JAR may predate terrain culling. Sample once at the fixed
    // pose, outside the timed interval, without linking against new code.
    private static List<Integer> terrain() throws ReflectiveOperationException {
        try {
            var type = Class.forName("dev.hekzory.whitehour.render.TerrainSections");
            return List.of((int) type.getMethod("considered").invoke(null), (int) type.getMethod("skipped").invoke(null));
        } catch (ClassNotFoundException missing) {
            return List.of();
        }
    }

    public static void drewHud(boolean instrument) {
        hudDrawn = scene < NAMES.length && instrument != NAMES[scene].equals("mist_warning");
    }

    static boolean inspectingBlock() {
        return scene < NAMES.length && (NAMES[scene].equals("post_reading") || NAMES[scene].equals("lantern_reading"));
    }

    static boolean besideJade() {
        return scene < NAMES.length && NAMES[scene].equals("compact_reading");
    }

    public static boolean warning() {
        return scene < NAMES.length && NAMES[scene].endsWith("_warning");
    }

    public static boolean clockWarning() {
        return scene < NAMES.length && NAMES[scene].equals("clock_warning");
    }

    private static boolean ready(Minecraft game, String name) {
        if (name.equals("menu")) return game.gui.screen() instanceof TitleScreen;
        if (name.equals("ui")) return game.gui.screen() == settings;
        if (name.endsWith("_tooltip")) return inventory != null && game.gui.screen() == inventory;
        if (game.level == null || game.player == null || game.gui.screen() != null) return false;
        boolean hide = !HUD.contains(name) && !name.startsWith("jade_") && !name.startsWith("hands_")
                && !name.startsWith("ward") && !name.startsWith("companion");
        if (game.gui.hud.isHidden() != hide) game.gui.hud.toggle();
        if (HUD.contains(name)) {
            if (name.equals("mist_warning") && (!game.player.blockPosition().equals(new BlockPos(72, 71, 3))
                    || Math.abs(ClientFog.strength() - 0.4875f) > 0.0005f)) return false;
            if (besideJade()) {
                if (!JadeCapture.rendered("jade_lantern")) return false;
                if (readingTick < 0) {
                    var item = game.player.getOffhandItem().getItem();
                    if (!BuiltInRegistries.ITEM.getKey(item).toString().equals("whitehour:mist_clock")) return false;
                    game.gameMode.useItem(game.player, InteractionHand.OFF_HAND);
                    readingTick = game.player.tickCount + 20;
                    return false;
                }
            }
            if (LEGACY_HUD) return true;
            if (checkClock) {
                // A forced phase can correct its deadline on the next server tick.
                // Read the clock during the warning, after that first update.
                if (ClientFog.warningProgress() <= 0 || game.player.tickCount < readingTick) return false;
                checkClock = false;
                game.gameMode.useItem(game.player, InteractionHand.MAIN_HAND);
                readingTick = game.player.tickCount + 16;
                return false;
            }
            if (game.player.tickCount > readingTick + 120) {
                throw new IllegalStateException("Missed the HUD for " + name + ", drawn=" + hudDrawn
                        + ", warning=" + ClientFog.warningProgress() + ", settled=" + settled);
            }
            return hudDrawn && (!warning() || ClientFog.warningProgress() >= 0);
        }
        if (name.startsWith("jade_")) return JadeCapture.rendered(name) && ClientFog.strength() == 0;

        var player = game.player;
        if (name.startsWith("hands_") || name.startsWith("lantern_")) {
            boolean portrait = name.startsWith("lantern_");
            if (player.position().distanceToSqr(0.5, 70, portrait ? 11.5 : 6.5) > 0.01) return false;
            String main = name.equals("hands_clock") ? "mist_clock" : "ward_lantern";
            String off = name.equals("hands_gauge") || name.equals("hands_reading") || name.equals("lantern_side")
                    ? "gauge_post" : "ward_lantern";
            return (!portrait || portraitReady)
                    && BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString().equals("whitehour:" + main)
                    && BuiltInRegistries.ITEM.getKey(player.getOffhandItem().getItem()).toString().equals("whitehour:" + off);
        }
        // The controller advances only after the previous screenshot has landed.
        // Confirm both the camera and the received server state before timing.
        BlockPos at = player.blockPosition();
        if (name.equals("transition") || name.equals("shore")) {
            boolean shore = name.equals("shore");
            if (shore && !game.level.hasChunk(4, 1)) return false;
            BlockPos pose = shore ? new BlockPos(84, 70, 11) : new BlockPos(72, 71, 3);
            return at.equals(pose) && ClientFog.exposure() == 0
                    && Math.abs(ClientFog.strength() - 0.4875f) < (shore ? 0.0005f : 0.01f);
        }
        if ((name.equals("transition_peak") || name.equals("companion_safe"))
                && ClientFog.strength() < Math.nextDown(1f)) return false;
        if (ClientFog.strength() < 0.99) return false;
        if (name.equals("bridge")) return at.equals(new BlockPos(72, 71, 0)) && game.level.hasChunk(4, 2);
        if (name.equals("water")) return at.equals(new BlockPos(84, 70, 11));
        if (name.equals("transition_peak")) return at.equals(new BlockPos(72, 71, 3)) && ClientFog.exposure() > 0;
        if (name.startsWith("wind")) return at.equals(new BlockPos(72, 71, 8)) && ClientFog.exposure() > 0;
        if (name.equals("ceiling")) return at.equals(new BlockPos(0, 95, -14)) && ClientFog.exposure() > 0;
        if (name.equals("ceiling_high")) return at.equals(new BlockPos(0, 96, -14)) && ClientFog.exposure() == 0;
        if (name.equals("shelter_window")) {
            return player.position().distanceToSqr(0.57, 70, -6.35) < 0.01 && ClientFog.sheltered()
                    && game.level.getBlockState(new BlockPos(-1, 74, -3)).is(Blocks.SPRUCE_PLANKS)
                    && game.level.getBlockState(new BlockPos(0, 74, -1)).is(Blocks.SPRUCE_PLANKS);
        }
        if (name.equals("shelter") || name.equals("breach")) {
            boolean inside = name.equals("shelter");
            return at.equals(new BlockPos(0, 70, -10)) && ClientFog.sheltered() == inside
                    && player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()
                    && (ClientFog.exposure() == 0) == inside;
        }
        if (name.startsWith("ward")) {
            var main = player.getMainHandItem();
            return at.equals(new BlockPos(0, 70, 2)) && ClientFog.lanterns().contains(new BlockPos(4, 73, 17))
                    && player.getOffhandItem().isEmpty() && (name.equals("ward") ? main.isEmpty()
                    : BuiltInRegistries.ITEM.getKey(main.getItem()).toString().equals("whitehour:gauge_post"));
        }
        if (name.startsWith("companion")) {
            return at.equals(new BlockPos(0, 70, 9)) && companionReady && ClientFog.exposure() == 0
                    && ClientFog.lanterns().contains(new BlockPos(0, 70, 3))
                    && ClientFog.lanterns().contains(new BlockPos(-2, 70, 23)) == name.equals("companion_safe");
        }
        if (!game.level.hasChunk(0, 1)) return false;
        if (name.equals("fog")) return player.position().distanceToSqr(0.5, 103, 0.5) < 0.01;
        if (ClientFog.exposure() <= 0 || player.position().distanceToSqr(0.5, 70, 0.5) >= 0.01) return false;
        return switch (name) {
            case "event", "wisp", "forest" -> player.getXRot() == 5;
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
            RenderTimer.FOG.close();
            RenderTimer.FRAME.close();
            game.options.fov().set(70);
            return;
        }
        age = null;
        hudDrawn = false;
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
            case "wisp" -> Illusions.clear();
            case "post_reading", "lantern_reading" -> {
                game.gameMode.useItemOn(game.player, InteractionHand.MAIN_HAND,
                        (BlockHitResult) game.hitResult);
                readingTick = game.player.tickCount + 8;
            }
            case "compact_reading" -> readingTick = -1;
            case "hands_reading", "clock_reading" -> {
                boolean gauge = NAMES[scene].equals("hands_reading");
                game.gameMode.useItem(game.player, gauge ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
                readingTick = game.player.tickCount + 20;
            }
            case "clock_warning", "mist_warning" -> {
                checkClock = clockWarning() && !LEGACY_HUD;
                readingTick = game.player.tickCount + 8;
            }
            case "clock_tooltip" -> {
                inventory = new TooltipCapture(game.player.getInventory());
                game.gui.setScreen(inventory);
            }
            case "gauge_tooltip" -> inventory.select(1);
            case "lantern_tooltip" -> inventory.select(2);
            case "passerby" -> {
                Illusions.clear();
                game.options.fov().set(42);
            }
            case "echo" -> {
                Illusions.clear();
                game.options.fov().set(70);
                EchoCapture.capture(game, BASELINE);
            }
            case "bridge" -> {
                game.options.setCameraType(CameraType.FIRST_PERSON);
                game.options.fov().set(70);
            }
            case "shore" -> game.options.fov().set(90);
            case "lantern_front" -> {
                game.gui.setScreen(null);
                inventory = null;
                game.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                game.options.fov().set(32);
            }
            default -> { /* The controller moves us to the next camera. */ }
        }
    }

    // Keep each real short-lived event visible, even on a slow GPU.
    static void releaseEncounter() {
        age = null;
        Illusions.clear();
    }

    // Sample one departing figure at ages 10, 20, ..., 60 on its original trail.
    static void advanceEncounter() {
        heldAge += 10;
    }

    static void stageEncounter(String name) throws ReflectiveOperationException {
        boolean passerby = name.equals("passerby");
        boolean wisp = name.equals("wisp");
        Field active;
        try {
            active = field(passerby || wisp ? name : "figure");
        } catch (NoSuchFieldException missing) {
            if ((passerby || wisp) && BASELINE) return; // Older versions show just the road.
            throw missing;
        }
        if (passerby || wisp) ((RandomSource) field("RANDOM").get(null)).setSeed(681);
        age = field("time");
        boolean stairs = name.equals("stairs");
        int encounterAge = stairs ? 10 : (passerby ? 23 : wisp ? 35 : 15);
        Illusions.trigger(passerby || wisp ? name : stairs ? "departing" : "silhouette");
        heldAge = age.getInt(null) + encounterAge;
        if (BASELINE && stairs && active.get(null) == null) {
            age = null;
            return;
        }
        if (active.get(null) == null) throw new IllegalStateException("Missing encounter " + name);
    }

    public static boolean signalling() {
        return scene < NAMES.length && NAMES[scene].equals("companion_signal");
    }

    public static int wispTime(int now) {
        return scene < NAMES.length && NAMES[scene].equals("wisp") && age != null ? heldAge : now;
    }

    public static void prepareRender(LevelRenderState level) {
        if (age != null) {
            try {
                age.setInt(null, heldAge);
            } catch (IllegalAccessException error) {
                throw new IllegalStateException(error);
            }
        }
        if (scene >= NAMES.length) return;
        String name = NAMES[scene];
        if (name.equals("wind_1")) level.gameTime += 20;
        if (name.equals("wind_2")) level.gameTime += 40;
        if (name.startsWith("companion")) {
            companionReady = false;
            // Walker is the only waypoint. Wait for vanilla to remove or restore it too.
            if (!BASELINE) {
                var connection = Minecraft.getInstance().getConnection();
                if (connection == null || connection.getWaypointManager().hasWaypoints() != name.equals("companion_safe")) return;
            }
            for (var entity : level.entityRenderStates) {
                if (!(entity instanceof AvatarRenderState avatar) || Math.abs(avatar.z - 16.5) > 0.01) continue;
                if (!BuiltInRegistries.ITEM.getKey(avatar.rightHandItemStack.getItem()).toString()
                        .equals("whitehour:ward_lantern")) continue;
                // Wait for FixedWalker to settle the actual player before checking the real name tag.
                if (Math.abs(avatar.bodyRot) != 180 || avatar.yRot != 0 || avatar.walkAnimationSpeed != 0) return;
                avatar.ageInTicks = 20;
                var pose = LanternPose.get(avatar);
                if (signalling() ? pose == null || pose.lift() < 1 : pose != null) return;
                boolean hidden = HIDDEN_NAMES && !name.equals("companion_safe");
                companionReady = hidden ? avatar.nameTag == null && avatar.scoreText == null
                        : avatar.nameTag != null && avatar.nameTag.getString().contains("Walker");
            }
            return;
        }
        if (!name.startsWith("lantern_")) return;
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
