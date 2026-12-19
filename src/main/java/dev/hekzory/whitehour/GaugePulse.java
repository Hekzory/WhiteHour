package dev.hekzory.whitehour;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Sent only to the player who confirmed a sealed room, including in clear weather. */
public record GaugePulse(boolean offhand) implements CustomPacketPayload {
    public static final Type<GaugePulse> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "gauge_pulse"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GaugePulse> CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, GaugePulse::offhand, GaugePulse::new);

    @Override public Type<GaugePulse> type() { return TYPE; }
}
