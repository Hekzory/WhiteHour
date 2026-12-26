package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.FogSnapshot;
import dev.hekzory.whitehour.InstrumentReading;
import dev.hekzory.whitehour.InstrumentReading.Source;
import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.render.InstrumentGrip;
import dev.hekzory.whitehour.world.WardSystem;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A short answer beside a hand or a visible target, independent of the vanilla action bar. */
public final class ReadingHud {
    private static final boolean MINIMAP = FabricLoader.getInstance().isModLoaded("xaerominimap");
    private static Notices notices = new Notices();

    private ReadingHud() {}

    static void init() {
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> clear());
        ClientPlayNetworking.registerGlobalReceiver(InstrumentReading.TYPE, (reading, context) -> {
            var client = context.client();
            if (!valid(client, reading) || reading.expired(client.level.getGameTime())) return;
            notices.inspect(reading);
            narrate(client);
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null || client.isPaused()) return;
            notices.advance(client.level.getGameTime());
            if (notices.reading() != null && !valid(client, notices.reading())
                    || notices.map() && !ClientFog.obscureMaps()) notices.hide();
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.OVERLAY_MESSAGE,
                Identifier.fromNamespaceAndPath(WhiteHour.ID, "readings"), ReadingHud::draw);
    }

    static void clear() {
        notices = new Notices();
        JadeReadings.clear();
    }

    static void changed(FogSnapshot previous, FogSnapshot next) {
        if (previous == null || !previous.dimension().equals(next.dimension())
                || (previous.phaseTicks() == 0) != (next.phaseTicks() == 0)) {
            clear();
        } else if (previous.phase() != next.phase()) {
            if (notices.phase(next.phase(), next.phaseEndsAt(), ClientFog.allPhaseMessages())) {
                narrate(Minecraft.getInstance());
            }
        } else if (previous.phaseEndsAt() != next.phaseEndsAt()) {
            notices.timeChanged();
        }
    }

    public static void mapDenied(Minecraft client) {
        if (notices.mapDenied()) narrate(client);
    }

    private static void narrate(Minecraft client) {
        if (client.level == null || !client.getNarrator().isActive()) return;
        var lines = notices.lines(client.level.getGameTime());
        client.getNarrator().saySystemNow(lines.title().copy().append(". ").append(lines.detail()));
    }

    private static boolean valid(Minecraft client, InstrumentReading reading) {
        var player = client.player;
        if (client.level == null || player == null || !player.isAlive() || player.isSpectator()
                || !client.level.dimension().identifier().equals(reading.dimension())) return false;
        if (reading.source().placed()) {
            return client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && hit.getBlockPos().equals(reading.position())
                    && WardSystem.instrument(client.level.getBlockState(reading.position())) == reading.source();
        }
        var stack = player.getItemInHand(reading.hand());
        return reading.source() == Source.CLOCK ? InstrumentGrip.clock(stack)
                : InstrumentGrip.gauge(stack) && player.blockPosition().equals(reading.position())
                && (reading.opening() == null || client.level.getBlockState(reading.opening())
                        .getValueOrElse(BlockStateProperties.OPEN, true));
    }

    private static void draw(GuiGraphicsExtractor graphics) {
        JadeReadings.beginFrame();
        if (!notices.active()) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.gui.hud.isHidden()
                || client.gui.screen() != null || client.gui.overlay() != null || !client.player.isAlive()) return;
        var reading = notices.reading();
        if (reading != null && reading.source().placed() && JadeReadings.visible(reading.position())) return;
        long now = client.level.getGameTime();
        float opacity = notices.opacity(now, graphics.partialTicks());
        if (opacity < 0.02f) return;
        var font = client.font;
        var lines = notices.lines(now);
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        int limit = ReadingLayout.lineWidth(width);
        var top = font.split(lines.title(), limit);
        var sub = lines.detail().getString().isEmpty() ? List.<FormattedCharSequence>of()
                : font.split(lines.detail(), limit);
        int textWidth = 0;
        for (var line : top) textWidth = Math.max(textWidth, font.width(line));
        for (var line : sub) textWidth = Math.max(textWidth, font.width(line));
        int inset = reading == null ? 21 : 6;
        int w = textWidth + inset + 6;
        int h = (top.size() + sub.size()) * (font.lineHeight + 1) + 7;
        var layout = anchor(client, reading, width, height, w, h);
        boolean corner = layout == null;
        if (corner) layout = ReadingLayout.corner(height, h, MINIMAP && !ClientFog.obscureMaps());
        int x = layout.x(), y = corner ? JadeReadings.avoid(x, layout.y(), w, h, height) : layout.y();
        int accent = color(notices.map() || reading != null && reading.source() == Source.POST
                ? 0xafe9e8 : 0xffd281, opacity);
        int light = color(0xfff8e7, opacity);
        int bg = color(0x0c141b, opacity * 0.86f);
        graphics.fill(x + 1, y, x + w - 1, y + h, bg);
        graphics.fill(x, y + 1, x + 1, y + h - 1, bg);
        graphics.fill(x + w - 1, y + 1, x + w, y + h - 1, bg);
        if (corner) {
            graphics.fill(x, y + 3, x + 1, y + h - 3, accent);
            if (reading == null) icon(graphics, x + 6, y + h / 2 - 5, accent);
        } else {
            graphics.fill(x + 1, y, x + 7, y + 1, accent);
            graphics.fill(x + w - 7, y + h - 1, x + w - 1, y + h, accent);
            int px = layout.pinX(), py = layout.pinY();
            if (py >= y + h) graphics.fill(px, y + h, px + 1, py, light);
            else if (px < x) graphics.fill(px, py, x, py + 1, light);
            else graphics.fill(x + w, py, px, py + 1, light);
            graphics.fill(px - 1, py, px + 2, py + 1, accent);
            graphics.fill(px, py - 1, px + 1, py + 2, accent);
        }
        int lineY = y + 4;
        boolean clock = reading != null && reading.source() == Source.CLOCK;
        for (var line : top) {
            graphics.text(font, line, x + inset, lineY, clock ? light : accent);
            lineY += font.lineHeight + 1;
        }
        for (var line : sub) {
            graphics.text(font, line, x + inset, lineY, clock ? accent : light);
            lineY += font.lineHeight + 1;
        }
    }

    private static void icon(GuiGraphicsExtractor graphics, int x, int y, int color) {
        if (notices.map()) {
            for (int i = 0; i < 3; i++) {
                int top = y + (i == 1 ? 2 : 1);
                graphics.fill(x + i * 4, top, x + i * 4 + 3, top + 8, color);
            }
        } else {
            graphics.fill(x + 4, y, x + 6, y + 1, color);
            graphics.fill(x + 3, y + 1, x + 7, y + 2, color);
            graphics.fill(x + 2, y + 2, x + 8, y + 7, color);
            graphics.fill(x + 1, y + 7, x + 9, y + 8, color);
            graphics.fill(x + 4, y + 9, x + 6, y + 10, color);
        }
    }

    private static int color(int rgb, float opacity) {
        return Math.round(opacity * 255) << 24 | rgb;
    }

    private static ReadingLayout anchor(Minecraft client, InstrumentReading reading, int width, int height, int w, int h) {
        if (reading == null || !client.options.getCameraType().isFirstPerson()) return null;
        var camera = client.gameRenderer.mainCamera();
        if (camera.isDetached()) return null;
        boolean placed = reading.source().placed();
        if (placed || reading.opening() != null) {
            var point = Vec3.atCenterOf(placed ? reading.position() : reading.opening());
            var eye = camera.position();
            var to = point.subtract(eye);
            if (camera.forwardVector().dot(to.toVector3f()) > 0
                    && (placed || client.level.clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, client.player)).getType() == HitResult.Type.MISS)) {
                var ndc = client.gameRenderer.projectPointToScreen(point);
                int px = (int) Math.round((ndc.x + 1) * width / 2);
                int py = (int) Math.round((1 - ndc.y) * height / 2);
                int radius = placed ? Math.max(16, (int) (height * 0.24 / Math.max(0.1, to.length()))) : 1;
                var target = ReadingLayout.target(width, height, w, h, px, py, radius);
                if (target != null || placed) return target;
            } else if (placed) return null;
        }
        var arm = reading.hand().asArm(client.player.getMainArm());
        return ReadingLayout.hand(width, height, w, h, arm == HumanoidArm.RIGHT);
    }
}
