package dev.hekzory.whitehour;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/** Only the hidden flag follows a tracked player. Their fog snapshot stays private. */
public final class NameVisibility {
    private static final AttributeModifier HIDE_LOCATOR = new AttributeModifier(
            Identifier.fromNamespaceAndPath(WhiteHour.ID, "hide_locator"), -1,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static AttachmentType<Boolean> hidden;

    private NameVisibility() {}

    static void init() {
        hidden = AttachmentRegistry.create(Identifier.fromNamespaceAndPath(WhiteHour.ID, "hidden_name"),
                builder -> builder.syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.allButTarget()));
        // A new player entity can briefly reveal its position before the next five-tick check.
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> Exposure.update(player, 0));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> Exposure.update(player, 0));
    }

    static void update(ServerPlayer target, float exposure) {
        boolean hide = WhiteHour.config().obscurePlayerNames && exposure > 0;
        // As with crouching, vanilla updates existing connections when the attribute changes.
        // Reconcile separately from the attachment since respawns can copy attributes.
        var range = target.getAttribute(Attributes.WAYPOINT_TRANSMIT_RANGE);
        if (range != null) {
            if (hide) range.addOrUpdateTransientModifier(HIDE_LOCATOR);
            else range.removeModifier(HIDE_LOCATOR);
        }
        if (hide == isHidden(target)) return;
        if (hide) target.setAttached(hidden, true);
        else target.removeAttached(hidden);
    }

    public static boolean isHidden(Player target) {
        return target.getAttachedOrElse(hidden, false);
    }
}
