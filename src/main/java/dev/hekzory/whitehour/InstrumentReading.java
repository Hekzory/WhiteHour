package dev.hekzory.whitehour;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;

/** One private inspection result. Deadlines use level game time, including the last partial second. */
public record InstrumentReading(Identifier dimension, Source source, InteractionHand hand, BlockPos position,
                                BlockPos opening, Component title, Component detail, long deadline)
        implements CustomPacketPayload {
    public enum Source {
        CLOCK, GAUGE, POST, LANTERN;

        public boolean placed() { return this == POST || this == LANTERN; }
    }

    public static final Type<InstrumentReading> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "reading_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, InstrumentReading> CODEC =
            StreamCodec.ofMember(InstrumentReading::write, InstrumentReading::read);

    @Override public Type<InstrumentReading> type() { return TYPE; }

    public boolean expired(long now) {
        return deadline != 0 && now >= deadline;
    }

    public long secondsLeft(long now) {
        return Math.max(0, deadline - now + 19) / 20;
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeIdentifier(dimension);
        buf.writeByte(source.ordinal());
        buf.writeBoolean(hand == InteractionHand.OFF_HAND);
        buf.writeBlockPos(position);
        buf.writeBoolean(opening != null);
        if (opening != null) buf.writeBlockPos(opening);
        ComponentSerialization.STREAM_CODEC.encode(buf, title);
        ComponentSerialization.STREAM_CODEC.encode(buf, detail);
        buf.writeVarLong(deadline);
    }

    private static InstrumentReading read(RegistryFriendlyByteBuf buf) {
        var dimension = buf.readIdentifier();
        int source = buf.readUnsignedByte();
        if (source >= Source.values().length) throw new IllegalArgumentException("Unknown instrument");
        return new InstrumentReading(dimension, Source.values()[source],
                buf.readBoolean() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND,
                buf.readBlockPos(), buf.readBoolean() ? buf.readBlockPos() : null,
                ComponentSerialization.STREAM_CODEC.decode(buf), ComponentSerialization.STREAM_CODEC.decode(buf),
                buf.readVarLong());
    }
}
