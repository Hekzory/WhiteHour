package dev.hekzory.whitehour.journal;

import dev.hekzory.whitehour.IllusionCue;
import dev.hekzory.whitehour.WhiteHour;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** A cue permits a report. Only the receiving client knows whether it played. */
public final class Encounters {
    private static final Map<UUID, Window> pending = new HashMap<>();

    private Encounters() {}

    public record Seen(Observation observation) implements CustomPacketPayload {
        public static final Type<Seen> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WhiteHour.ID, "seen_v1"));
        static final StreamCodec<RegistryFriendlyByteBuf, Seen> CODEC = StreamCodec.of(
                (buf, seen) -> buf.writeEnum(seen.observation), buf -> new Seen(buf.readEnum(Observation.class)));

        @Override public Type<Seen> type() { return TYPE; }
    }

    public static void init() {
        PayloadTypeRegistry.serverboundPlay().register(Seen.TYPE, Seen.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Seen.TYPE, (report, context) -> {
            ServerPlayer player = context.player();
            var window = pending.get(player.getUUID());
            if (window != null && player.isAlive() && !player.isSpectator()
                    && window.accept(report.observation, context.server().getTickCount())) {
                Journal.observe(player, report.observation);
            }
        });
    }

    public static void send(ServerPlayer player, String cue) {
        ServerPlayNetworking.send(player, new IllusionCue(cue));
        window(player).sent(cue, player.level().getServer().getTickCount());
    }

    public static void bell(ServerPlayer player, Observation strike) {
        window(player).bell(strike, player.level().getServer().getTickCount());
    }

    private static Window window(ServerPlayer player) {
        return pending.computeIfAbsent(player.getUUID(), key -> new Window());
    }

    public static void forget(ServerPlayer player) { pending.remove(player.getUUID()); }
    public static void clear() { pending.clear(); }

    static final class Window {
        // A latecomer gives the player 100 ticks to turn around, then appears for 29.
        private static final int TIMEOUT = 200;
        private final EnumMap<Observation, Integer> sent = new EnumMap<>(Observation.class);

        void sent(String cue, int tick) {
            if (IllusionCue.isFigure(cue)) {
                sent.put(Observation.FIGURE, tick);
                if (cue.equals("pair")) sent.put(Observation.PAIR, tick);
            } else switch (cue) {
                case "wisp" -> sent.put(Observation.WISP, tick);
                case "passerby" -> sent.put(Observation.PASSERBY, tick);
                case "footsteps" -> sent.put(Observation.STEPS, tick);
            }
        }

        void bell(Observation strike, int tick) {
            if (strike != Observation.BELL && strike != Observation.RETREAT) throw new IllegalArgumentException("Not a bell");
            sent.put(strike, tick);
        }

        boolean accept(Observation observation, int tick) {
            Integer start = sent.remove(observation);
            if (start == null || tick - start < 0 || tick - start > TIMEOUT) return false;
            if (observation == Observation.PAIR) sent.remove(Observation.FIGURE);
            return true;
        }
    }
}
