package dev.hekzory.whitehour.journal;

import dev.hekzory.whitehour.WhiteHour;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** An old spread must not mark a newer addition as read. */
public record JournalRead(Page page, int revision) implements CustomPacketPayload {
    public static final Type<JournalRead> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "journal_read_v1"));
    static final StreamCodec<RegistryFriendlyByteBuf, JournalRead> CODEC = StreamCodec.of(
            (buf, read) -> buf.writeEnum(read.page).writeVarInt(read.revision),
            buf -> new JournalRead(buf.readEnum(Page.class), buf.readVarInt()));

    public JournalRead(Page page, JournalState displayed) {
        this(page, displayed.revision(page));
    }

    JournalState apply(JournalState state) {
        return revision > 0 && revision == state.revision(page) ? state.read(page) : state;
    }

    @Override public Type<JournalRead> type() { return TYPE; }
}
