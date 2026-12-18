package dev.hekzory.whitehour;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Only the nameplate flag follows a tracked player. Their fog snapshot stays private. */
public final class NameVisibility {
    private static AttachmentType<Boolean> hidden;

    private NameVisibility() {}

    static void init() {
        hidden = AttachmentRegistry.create(Identifier.fromNamespaceAndPath(WhiteHour.ID, "hidden_name"),
                builder -> builder.syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.allButTarget()));
    }

    static void update(ServerPlayer target, float exposure) {
        boolean hide = WhiteHour.config().obscurePlayerNames && exposure > 0;
        if (hide == isHidden(target)) return;
        if (hide) target.setAttached(hidden, true);
        else target.removeAttached(hidden);
    }

    public static boolean isHidden(Player target) {
        return target.getAttachedOrElse(hidden, false);
    }
}
