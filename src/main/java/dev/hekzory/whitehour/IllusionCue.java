package dev.hekzory.whitehour;

import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** An operator can request a test cue. Each client still applies its own accessibility settings. */
public record IllusionCue(String name) implements CustomPacketPayload {
    static final List<String> NAMES = List.of("footsteps", "parallel", "creak", "bell", "rustle",
            "silhouette", "crossing", "presence", "silence");
    public static final Type<IllusionCue> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "cue_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IllusionCue> CODEC = StreamCodec.of(
            (buf, cue) -> buf.writeUtf(cue.name, 24), buf -> new IllusionCue(buf.readUtf(24)));

    public IllusionCue {
        if (!NAMES.contains(name)) throw new IllegalArgumentException("Invalid illusion cue");
    }

    @Override public Type<IllusionCue> type() { return TYPE; }
}
