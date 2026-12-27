package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** The server checks obstructions once. Only the inspecting player receives the visible arcs. */
public record WardBoundary(Identifier dimension, BlockPos lamp, int radius, long mask) implements CustomPacketPayload {
    private static final int POINTS = 48;
    public static final Type<WardBoundary> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "ward_boundary_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WardBoundary> CODEC =
            StreamCodec.ofMember(WardBoundary::write, buf -> new WardBoundary(
                    buf.readIdentifier(), buf.readBlockPos(), buf.readUnsignedByte(), buf.readLong()));

    public WardBoundary {
        if (radius < 1 || radius > 32 || (mask >>> POINTS) != 0) throw new IllegalArgumentException("Invalid ward boundary");
    }

    static WardBoundary trace(Identifier dimension, BlockPos lamp, int radius, Predicate<Vec3> reaches) {
        long mask = 0;
        Vec3 center = Vec3.atCenterOf(lamp);
        for (int i = 0; i < POINTS; i++) {
            if (reaches.test(point(center, radius, i))) mask |= 1L << i;
        }
        return new WardBoundary(dimension, lamp, radius, mask);
    }

    public void forEachVisible(Consumer<Vec3> emit) {
        Vec3 center = Vec3.atCenterOf(lamp);
        for (long bits = mask; bits != 0; bits &= bits - 1) {
            emit.accept(point(center, radius, Long.numberOfTrailingZeros(bits)));
        }
    }

    private static Vec3 point(Vec3 center, int radius, int i) {
        double angle = i * (2 * Math.PI / POINTS);
        return center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    @Override public Type<WardBoundary> type() { return TYPE; }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeIdentifier(dimension);
        buf.writeBlockPos(lamp);
        buf.writeByte(radius);
        buf.writeLong(mask);
    }
}
