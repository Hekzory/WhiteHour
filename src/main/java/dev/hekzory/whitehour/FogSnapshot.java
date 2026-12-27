package dev.hekzory.whitehour;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Clientbound only. Players receive their own conditions, never another player's state. */
public record FogSnapshot(Identifier dimension, int ceiling, int denseBelow, int visibilityBlocks, float strength, float exposure,
                          float disorientation, boolean sheltered, boolean warded, boolean obscureMaps, int lanternRadius,
                          List<BlockPos> lanterns, BlockPos opening, long phaseEndsAt, int phaseTicks, float dialStart,
                          Phase phase, float progress, MistPattern pattern, int windSeed) implements CustomPacketPayload {
    public static final Type<FogSnapshot> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "fog_v6"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FogSnapshot> CODEC =
            StreamCodec.ofMember(FogSnapshot::write, FogSnapshot::read);
    private static final Phase[] PHASES = Phase.values();
    private static final MistPattern[] PATTERNS = MistPattern.values();

    public FogSnapshot {
        lanterns = List.copyOf(lanterns);
        if (lanterns.size() > 8 || denseBelow >= ceiling || lanternRadius < 1 || lanternRadius > 32
                || visibilityBlocks < 12 || visibilityBlocks > 96
                || phaseTicks < 0 || phaseTicks > 1728000 || !normalized(dialStart)
                || phase == null || !normalized(progress) || pattern == null || windSeed < 0 || windSeed > MistPattern.MAX_WIND_SEED
                || !normalized(strength) || !normalized(exposure) || !normalized(disorientation)) {
            throw new IllegalArgumentException("Invalid fog snapshot");
        }
    }

    public float dial(long gameTime) {
        if (phaseTicks == 0) return -1;
        // Follow the actual fog front during transitions. Clear progress measures dew instead.
        if (phase == Phase.WARNING || phase == Phase.RETREAT) return (phase.ordinal() + progress) * 0.25f;
        return InstrumentReadings.dial(phase, phaseTicks, phaseEndsAt - gameTime, dialStart);
    }

    /** The server tests protection at the body, independently of the eight lamps visible from the eyes. */
    public float gauge(double y, float visualStrength) {
        if (sheltered || warded || y >= ceiling) return 0;
        return phase == Phase.WHITEOUT ? exposure : visualStrength * InstrumentReadings.density(y, ceiling, denseBelow);
    }

    private static boolean normalized(float n) { return n >= 0 && n <= 1; }

    @Override public Type<FogSnapshot> type() { return TYPE; }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeIdentifier(dimension);
        buf.writeInt(ceiling);
        buf.writeInt(denseBelow);
        buf.writeByte(visibilityBlocks);
        buf.writeFloat(strength);
        buf.writeFloat(exposure);
        buf.writeFloat(disorientation);
        buf.writeBoolean(sheltered);
        buf.writeBoolean(warded);
        buf.writeBoolean(obscureMaps);
        buf.writeByte(lanternRadius);
        buf.writeByte(lanterns.size());
        for (BlockPos pos : lanterns) buf.writeBlockPos(pos);
        buf.writeBoolean(opening != null);
        if (opening != null) buf.writeBlockPos(opening);
        buf.writeVarLong(phaseEndsAt);
        buf.writeVarInt(phaseTicks);
        buf.writeFloat(dialStart);
        buf.writeByte(phase.ordinal());
        buf.writeFloat(progress);
        buf.writeByte(pattern.ordinal());
        buf.writeShort(windSeed);
    }

    private static FogSnapshot read(RegistryFriendlyByteBuf buf) {
        var dimension = buf.readIdentifier();
        int ceiling = buf.readInt(), dense = buf.readInt();
        int visibility = buf.readUnsignedByte();
        float strength = buf.readFloat(), exposure = buf.readFloat(), confusion = buf.readFloat();
        boolean shelter = buf.readBoolean(), ward = buf.readBoolean(), obscure = buf.readBoolean();
        int radius = buf.readUnsignedByte(), count = buf.readUnsignedByte();
        if (count > 8) throw new IllegalArgumentException("Too many ward lights");
        List<BlockPos> lights = new ArrayList<>(count);
        for (int i = 0; i < count; i++) lights.add(buf.readBlockPos());
        BlockPos opening = buf.readBoolean() ? buf.readBlockPos() : null;
        long end = buf.readVarLong();
        int duration = buf.readVarInt();
        float dialStart = buf.readFloat();
        int phase = buf.readUnsignedByte();
        if (phase >= PHASES.length) throw new IllegalArgumentException("Invalid mist phase");
        float progress = buf.readFloat();
        int pattern = buf.readUnsignedByte();
        if (pattern >= PATTERNS.length) throw new IllegalArgumentException("Invalid mist pattern");
        return new FogSnapshot(dimension, ceiling, dense, visibility, strength, exposure, confusion, shelter, ward, obscure,
                radius, lights, opening, end, duration, dialStart, PHASES[phase], progress, PATTERNS[pattern], buf.readUnsignedShort());
    }
}
