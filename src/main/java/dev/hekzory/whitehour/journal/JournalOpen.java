package dev.hekzory.whitehour.journal;

import dev.hekzory.whitehour.WhiteHour;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Display IDs reference recipes already sent in the reader's vanilla recipe book. */
public record JournalOpen(JournalState state, int radius, int chargeSeconds, int lantern, int gauge, int clock)
        implements CustomPacketPayload {
    public static final Type<JournalOpen> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "journal_open_v1"));
    static final StreamCodec<RegistryFriendlyByteBuf, JournalOpen> CODEC = StreamCodec.composite(
            ByteBufCodecs.fromCodecWithRegistries(JournalState.CODEC), JournalOpen::state,
            ByteBufCodecs.VAR_INT, JournalOpen::radius,
            ByteBufCodecs.VAR_INT, JournalOpen::chargeSeconds,
            ByteBufCodecs.VAR_INT, JournalOpen::lantern,
            ByteBufCodecs.VAR_INT, JournalOpen::gauge,
            ByteBufCodecs.VAR_INT, JournalOpen::clock, JournalOpen::new);

    public JournalOpen {
        if (radius < 1 || radius > 32 || chargeSeconds < 0 || chargeSeconds > 86400
                || lantern < -1 || gauge < -1 || clock < -1) throw new IllegalArgumentException("Invalid journal snapshot");
    }

    public int displayId(Page page) {
        return switch (page) {
            case LANTERN -> lantern;
            case GAUGE -> gauge;
            case CLOCK -> clock;
            default -> -1;
        };
    }

    @Override public Type<JournalOpen> type() { return TYPE; }
}
