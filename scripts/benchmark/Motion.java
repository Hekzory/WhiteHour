package dev.hekzory.capture;

import com.google.gson.Gson;
import dev.hekzory.whitehour.client.ClientFog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityTypes;

/** Untimed player poses, stepped camera sweeps and continuous camera paths. */
public final class Motion {
    private static final Path REQUEST = Path.of("pose.json");
    public record View(double x, double y, double z, float yaw, float pitch) {}
    private record Pose(String name, double x, double y, double z, float yaw, float pitch,
                        boolean boat, double hullY, float warning, boolean last, boolean continuous, View[] path,
                        View camera, int[] marker, String instrument) {}
    private static Pose pose;
    private static View boatView;
    private static int frame = -1;
    private static int settled;
    private static int eyeTick;
    private static long since;
    private static long requested;
    private static final AtomicInteger remaining = new AtomicInteger();
    private static volatile IOException failure;
    private static boolean saving;
    private static volatile boolean saved;
    private static Path terminal;

    private Motion() {}

    public static View view() {
        if (pose != null && pose.camera != null) return pose.camera;
        return frame < 0 ? boatView : pose.path[frame];
    }

    public static boolean continuous() {
        return frame >= 0 && pose.continuous;
    }

    static boolean atCarving() {
        return pose != null && pose.camera != null;
    }

    static void frame(Minecraft game) throws IOException, ReflectiveOperationException {
        if (failure != null) throw failure;
        if (saving) {
            if (!saved) return;
            if (pose.last) game.stop();
            saved = saving = false;
            pose = null;
            Scenes.releaseEncounter();
        }
        if (pose == null) {
            if (!Files.isRegularFile(REQUEST)) return;
            pose = new Gson().fromJson(Files.readString(REQUEST), Pose.class);
            Files.delete(REQUEST);
            remaining.set(pose.path == null ? 1 : pose.path.length);
            if (pose.name.equals("stairs")) game.options.fov().set(38);
            if (pose.camera != null) {
                game.options.fov().set(70);
                // Keep random torch smoke out of the workshop interior.
                game.particleEngine.clearParticles();
            }
            settled = 0;
            since = 0;
            requested = System.nanoTime();
        }
        var p = game.player;
        if (System.nanoTime() - requested > 60_000_000_000L) {
            throw new IllegalStateException("Could not reach " + pose.name + " frame " + frame
                    + " at " + (p == null ? "no player" : p.position() + ", yaw " + p.getYRot()
                    + ", pitch " + p.getXRot() + ", vehicle " + p.getVehicle()) + ", camera " + view()
                    + ", strength " + ClientFog.strength() + ", warning " + ClientFog.warningProgress());
        }
        if (p == null || game.level == null) return;
        if (pose.name.startsWith("discovery_") || pose.name.startsWith("journal_")) {
            boolean ready = pose.name.startsWith("journal_") ? JournalCapture.ready(game, pose.name)
                    : TooltipCapture.discoveryReady(game, pose.name);
            if (!ready) {
                settled = 0;
                return;
            }
            if (++settled >= 4) capture(game, pose.name, true);
            return;
        }
        if (game.gui.screen() != null) return;
        if (frame >= 0) {
            renderView(game);
            return;
        }
        if (Math.abs(p.getX() - pose.x) > 0.06 || Math.abs(p.getZ() - pose.z) > 0.06
                || (pose.boat ? !aboard(game) : Math.abs(p.getY() - pose.y) > 0.06)
                || Math.abs(Mth.wrapDegrees(p.getYRot() - pose.yaw)) > 1 || Math.abs(p.getXRot() - pose.pitch) > 1
                || !game.levelRenderer.hasRenderedAllSections() || !environmentReady(game)) {
            settled = 0;
            return;
        }
        if (since == 0) since = System.nanoTime();
        if (pose.name.startsWith("warning_")) {
            // The camera stays on the road. Only the deadline and its
            // smoothed client strength change between successive stops.
            if (++settled < 2) return;
        } else if (++settled < 6 || System.nanoTime() - since < 500_000_000L) return;
        if (pose.path == null) {
            if ((pose.boat || pose.name.startsWith("hearth_")) && !CaptureEffects.ready(game, pose.name, pose.boat)) {
                if (pose.boat) {
                    // Keep the real seat offset but remove the remaining
                    // sub-pixel interpolation of the floating hull.
                    double y = pose.hullY + (p.getEyeY() - p.getVehicle().getY());
                    boatView = new View(pose.x, y, pose.z, pose.yaw, pose.pitch);
                }
                return;
            }
            CaptureEffects.release();
            boatView = null;
            capture(game, pose.name, true);
            return;
        }
        if (!pose.continuous) {
            // The actor stays at the anchor. All stops share its real eye
            // height, including the fractional support height on lily pads.
            for (int i = 0; i < pose.path.length; i++) {
                View stop = pose.path[i];
                pose.path[i] = new View(stop.x, p.getEyeY(), stop.z, stop.yaw, stop.pitch);
            }
        }
        if (pose.name.equals("stairs")) Scenes.stageEncounter("stairs");
        settled = 0;
        frame = 0;
    }

    private static boolean aboard(Minecraft game) {
        var p = game.player;
        var boat = p.getVehicle();
        if (boat == null || boat.getType() != EntityTypes.SPRUCE_BOAT || boat.getControllingPassenger() != p
                || !boat.isInWater() || boat.position().distanceToSqr(pose.x, pose.hullY, pose.z) > 1e-8
                || Math.abs(boat.getDeltaMovement().y) > 1e-5) return false;
        var seat = boat.getPassengerRidingPosition(p).subtract(p.getVehicleAttachmentPoint(boat));
        var camera = game.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        return p.position().distanceToSqr(seat) < 1e-8
                && camera.pos.distanceToSqr(seat.x, seat.y + p.getEyeHeight(), seat.z) < 1e-8;
    }

    private static boolean environmentReady(Minecraft game) {
        if (pose.camera != null) {
            // The player stays at one anchor. Wait for the actual carving and the new camera
            // to reach the renderer, even when a distant section initially has no mesh.
            var marker = new BlockPos(pose.marker[0], pose.marker[1], pose.marker[2]);
            var block = game.level.getBlockState(marker).getBlock();
            var camera = game.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
            return BuiltInRegistries.BLOCK.getKey(block).toString().equals("whitehour:" + pose.instrument + "_inscription")
                    && camera.pos.distanceToSqr(pose.camera.x, pose.camera.y, pose.camera.z) < 1e-8
                    && Math.abs(Mth.wrapDegrees(camera.yRot - pose.camera.yaw)) < 0.01f
                    && Math.abs(camera.xRot - pose.camera.pitch) < 0.01f
                    && ClientFog.strength() == 0;
        }
        if (pose.warning > 0 && (Math.abs(ClientFog.warningProgress() - pose.warning) > 0.001f
                || Math.abs(ClientFog.strength() - 0.65f * ClientFog.warningProgress()) > 0.00015f)) return false;
        if (pose.continuous) return ClientFog.strength() >= Math.nextDown(1f)
                && ClientFog.exposure() > 0 && ClientFog.lanterns().isEmpty() && ClientFog.windSeed() == 0;
        // The server refreshes nearby lights once per second. Wait for the
        // new ward list after teleporting back from the shore.
        if (pose.name.startsWith("approach_")) return ClientFog.strength() >= 0.99f
                && ClientFog.lanterns().contains(new BlockPos(4, 73, 17));
        if (pose.name.startsWith("hearth_") || pose.name.equals("door_4") || pose.name.equals("door_5")) {
            return ClientFog.sheltered();
        }
        return switch (pose.name) {
            // Coming back from the shore, the section queue can be empty
            // before the two distant spruces arrive on the client's right.
            case "warning_0" -> treeReady(game, -20, 32) && treeReady(game, -37, 45);
            case "dew" -> ClientFog.afterglow() > 0;
            case "treeline" -> game.level.hasChunk(-3, -5) && game.level.hasChunk(-3, -6)
                    && ClientFog.exposure() > 0;
            case "stairs", "glass" -> ClientFog.exposure() > 0;
            default -> true;
        };
    }

    private static boolean treeReady(Minecraft game, int x, int z) {
        var renderer = game.levelRenderer;
        var area = renderer.viewArea();
        if (area == null || !game.level.hasChunk(x >> 4, z >> 4)) return false;
        for (int y = 70; y <= 86; y += 16) {
            var section = area.getRenderSectionAt(new BlockPos(x, y, z));
            if (section == null || section.hasCompileTaskScheduled() || !section.getSectionMesh().hasRenderableLayers()
                    || !renderer.visibleSections().contains(section)) return false;
        }
        return true;
    }

    private static void renderView(Minecraft game) {
        var level = game.gameRenderer.gameRenderState().levelRenderState;
        var camera = level.cameraRenderState;
        var expected = view();
        if (camera.pos.distanceToSqr(expected.x, expected.y, expected.z) > 1e-8
                || camera.yRot != expected.yaw || camera.xRot != expected.pitch
                || level.gameTime != 12600 || level.worldPartialTicks != 0) {
            throw new IllegalStateException("Unexpected camera or clock at " + pose.name + " frame " + frame);
        }
        if (pose.continuous) {
            // Never insert extra renders in the road or flight sequences.
            if (!environmentReady(game)) throw new IllegalStateException("Unstable wind at " + pose.name);
        } else {
            if (!game.level.hasChunk(camera.blockPos.getX() >> 4, camera.blockPos.getZ() >> 4)
                    || !game.levelRenderer.hasRenderedAllSections() || !environmentReady(game)) {
                settled = 0;
                return;
            }
            // Atmosphere.tick samples the last rendered eye. Wait for that
            // tick after a move and for a full light scan at the windows.
            if (settled++ == 0) {
                eyeTick = game.player.tickCount;
                return;
            }
            int ticks = switch (pose.name) {
                case "glass" -> 6;
                case "treeline", "cliff", "dew" -> 1;
                default -> 0;
            };
            if (game.player.tickCount - eyeTick < ticks) return;
        }
        String name = pose.name + "_" + frame;
        boolean done = ++frame == pose.path.length;
        if (done) frame = -1;
        else if (pose.name.equals("stairs")) Scenes.advanceEncounter();
        settled = 0;
        requested = System.nanoTime();
        capture(game, name, done);
    }

    private static void capture(Minecraft game, String name, boolean last) {
        Path output = Path.of(name + ".png");
        saving = last;
        if (last) terminal = output;
        Screenshot.takeScreenshot(game.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                Path part = Path.of(output + ".part");
                image.writeToFile(part);
                if (!last) Files.move(part, output);
                // Readbacks may finish out of order. Only publish the final
                // marker once every PNG in this request is on disk.
                if (remaining.decrementAndGet() == 0) {
                    Files.move(Path.of(terminal + ".part"), terminal);
                    saved = true;
                }
            } catch (IOException error) {
                failure = error;
            }
        });
    }
}
