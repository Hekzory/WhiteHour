package dev.hekzory.whitehour;

import java.util.List;
import java.util.stream.Stream;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** The server selects automatic and test cues. Local volume applies during playback. */
public record IllusionCue(String name) implements CustomPacketPayload {
    static final List<String> VISUAL = List.of("silhouette", "crossing", "passerby",
            "watcher", "companion", "latecomer", "waiting", "departing", "pair");
    static final List<String> NAMES = Stream.concat(VISUAL.stream(),
            Stream.of("wisp", "footsteps", "parallel", "creak", "rockfall", "memory", "bell", "rustle", "presence", "silence")).toList();
    public static final Type<IllusionCue> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "cue_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IllusionCue> CODEC = StreamCodec.of(
            (buf, cue) -> buf.writeUtf(cue.name, 24), buf -> new IllusionCue(buf.readUtf(24)));

    // The light can replace one scheduled visual. Never include it in the recurring pool.
    static boolean visual(String id) { return id.equals("wisp") || VISUAL.contains(id); }

    public static boolean isFigure(String id) { return VISUAL.contains(id) && !id.equals("passerby"); }

    public IllusionCue {
        if (!NAMES.contains(name)) throw new IllegalArgumentException("Invalid illusion cue");
    }

    @Override public Type<IllusionCue> type() { return TYPE; }
}
