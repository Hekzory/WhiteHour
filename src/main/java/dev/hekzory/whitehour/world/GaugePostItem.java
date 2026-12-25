package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.GaugePulse;
import dev.hekzory.whitehour.WhiteHour;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.TrailParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** A use in the air checks the player's position. Block placement stays available during the reading. */
final class GaugePostItem extends BlockItem {
    private final Map<ServerPlayer, Long> nextSurvey = new WeakHashMap<>();

    GaugePostItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player.isSpectator()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server && WhiteHour.activeTicks() >= nextSurvey.getOrDefault(server, 0L)) {
            nextSurvey.put(server, WhiteHour.activeTicks() + 20);
            survey(server, hand);
        }
        return InteractionResult.SUCCESS;
    }

    private static void survey(ServerPlayer player, InteractionHand hand) {
        if (!WhiteHour.enabled(player.level())) {
            player.sendOverlayMessage(Component.translatable("whitehour.ward.outside"));
            return;
        }
        var result = Shelter.survey(player);
        var lines = new ArrayList<Component>(3);
        if (WhiteHour.clearWeather()) lines.add(Component.translatable("whitehour.gauge.clear"));
        if (result == null) lines.add(Component.translatable("whitehour.ward.high"));
        else if (result.graceSeconds() > 0) lines.add(Component.translatable(result.messageKey(), result.graceSeconds()));
        else lines.add(Component.translatable(result.messageKey()));
        lines.add(Component.translatable(WardSystem.warded(player)
                ? "whitehour.ward.protected" : "whitehour.ward.unprotected"));
        WardSystem.showReading(player, lines);

        if (result == null) return;
        if (result.opening() != null) {
            draft(player, Vec3.atCenterOf(result.opening()));
        } else if (result.route() == AirSearch.Route.SEALED && ServerPlayNetworking.canSend(player, GaugePulse.TYPE)) {
            ServerPlayNetworking.send(player, new GaugePulse(hand == InteractionHand.OFF_HAND));
        }
    }

    private static void draft(ServerPlayer player, Vec3 inlet) {
        if (!visible(player, inlet)) return;
        Vec3 inward = player.getEyePosition().subtract(inlet);
        if (inward.lengthSqr() < 0.5) return;
        Vec3 end = inlet.add(inward.normalize().scale(Math.min(0.75, inward.length() * 0.4)));
        // A short bowed thread stays visible against the sky even when looking straight at the opening.
        Vec3 across = new Vec3(-inward.z, 0, inward.x).normalize();
        for (int i = 0; i < 7; i++) {
            double curl = Math.sin(i * Math.PI / 6);
            Vec3 from = inlet.add(across.scale(0.10 * curl)).add(0, 0.24 - 0.08 * i, 0);
            Vec3 to = end.add(across.scale(0.27 * curl)).add(0, -0.03 - 0.08 * i, 0);
            if (visible(player, from) && visible(player, to)) {
                player.level().sendParticles(player, new TrailParticleOption(to, 0xd7f9fa, 19 + i * 2),
                        false, false, from.x, from.y, from.z, 1, 0, 0, 0, 0);
            }
        }
    }

    private static boolean visible(ServerPlayer player, Vec3 point) {
        // Check real collision shapes, including glass, regardless of the lantern transparency tags.
        var chunks = player.level().getChunkSource();
        return WardSystem.obstruction(null, player.getEyePosition(), point, pos -> {
            var chunk = chunks.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? null : chunk.getBlockState(pos).getCollisionShape(chunk, pos);
        }) == null;
    }
}
