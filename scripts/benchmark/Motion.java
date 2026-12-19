package dev.hekzory.capture;

import com.google.gson.Gson;
import dev.hekzory.whitehour.client.ClientFog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

/** Untimed poses and continuous camera paths. Each request is published by atomic rename. */
public final class Motion {
    private static final Path REQUEST = Path.of("pose.json");
    public record View(double x, double y, double z, float yaw, float pitch) {}
    private record Pose(String name, double x, double y, double z, float yaw, float pitch,
                        boolean boat, float warning, boolean last, View[] path) {}
    private static Pose pose;
    private static int frame = -1;
    private static int settled;
    private static long since;
    private static long requested;
    private static boolean saving;
    private static volatile boolean saved;

    private Motion() {}

    public static View view() {
        return frame < 0 ? null : pose.path[frame];
    }

    static void frame(Minecraft game) throws IOException, ReflectiveOperationException {
        if (saving) {
            if (saved) {
                if (pose.last) game.stop();
                saved = saving = false;
                pose = null;
                Scenes.releaseEncounter();
            }
            return;
        }
        if (frame >= 0) {
            // Validate what the renderer actually saw. A stalled camera or a
            // moving clock would invalidate the comparison on both revisions.
            var level = game.gameRenderer.gameRenderState().levelRenderState;
            var camera = level.cameraRenderState;
            var expected = view();
            if (camera.pos.distanceToSqr(expected.x, expected.y, expected.z) > 1e-8
                    || camera.yRot != expected.yaw || camera.xRot != expected.pitch
                    || level.gameTime != 12600 || level.worldPartialTicks != 0
                    || ClientFog.strength() < Math.nextDown(1f) || ClientFog.windSeed() != 0) {
                throw new IllegalStateException("Unexpected camera or wind at " + pose.name + " frame " + frame);
            }
            String name = pose.name + "_" + frame;
            boolean done = ++frame == pose.path.length;
            if (done) frame = -1;
            capture(game, name, done);
            return;
        }
        if (pose == null) {
            if (!Files.isRegularFile(REQUEST)) return;
            pose = new Gson().fromJson(Files.readString(REQUEST), Pose.class);
            Files.delete(REQUEST);
            if (pose.name.startsWith("stairs_")) game.options.fov().set(38);
            settled = 0;
            since = 0;
            requested = System.nanoTime();
        }
        var p = game.player;
        if (p == null || game.level == null || game.gui.screen() != null) return;
        if (System.nanoTime() - requested > 60_000_000_000L) {
            throw new IllegalStateException("Could not reach " + pose + " at " + p.position()
                    + ", yaw " + p.getYRot() + ", pitch " + p.getXRot() + ", passenger " + p.isPassenger());
        }
        if (Math.abs(p.getX() - pose.x) > 0.06 || Math.abs(p.getZ() - pose.z) > 0.06
                || (pose.boat ? !p.isPassenger() : Math.abs(p.getY() - pose.y) > 0.06)
                || Math.abs(Mth.wrapDegrees(p.getYRot() - pose.yaw)) > 1 || Math.abs(p.getXRot() - pose.pitch) > 1
                || !game.levelRenderer.hasRenderedAllSections()) {
            settled = 0;
            return;
        }
        if (pose.warning > 0 && (Math.abs(ClientFog.warningProgress() - pose.warning) > 0.001f
                || Math.abs(ClientFog.strength() - 0.65f * pose.warning) > 0.005f)) return;
        // The server refreshes nearby lights once per second. Wait for the
        // new ward list after teleporting back from the shore.
        if (pose.name.startsWith("approach_") && (ClientFog.strength() < 0.99f
                || !ClientFog.lanterns().contains(new BlockPos(4, 73, 17)))) return;
        if (pose.name.startsWith("dew") && ClientFog.afterglow() <= 0) return;
        if (pose.path != null && (ClientFog.strength() < Math.nextDown(1f) || ClientFog.exposure() <= 0
                || !ClientFog.lanterns().isEmpty())) return;
        if ((pose.name.startsWith("hearth_") || pose.name.equals("door_4") || pose.name.equals("door_5"))
                && !ClientFog.sheltered()) return;
        if ((pose.name.startsWith("stairs_") || pose.name.startsWith("glass_")) && ClientFog.exposure() <= 0) return;
        if (since == 0) {
            since = System.nanoTime();
            if (pose.name.startsWith("stairs")) Scenes.stageEncounter(pose.name);
        }
        if (++settled < 6 || System.nanoTime() - since < 500_000_000L) return;
        if (pose.path != null) frame = 0;
        else capture(game, pose.name, true);
    }

    // Queue one screenshot per render. Only the last needs to wait for
    // readback before we accept another request.
    private static void capture(Minecraft game, String name, boolean last) {
        saving = last;
        String filename = name + ".png";
        Screenshot.takeScreenshot(game.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(Path.of(filename + ".part"));
                Files.move(Path.of(filename + ".part"), Path.of(filename));
                if (last) saved = true;
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
    }
}
