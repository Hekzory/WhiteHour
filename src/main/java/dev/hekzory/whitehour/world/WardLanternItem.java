package dev.hekzory.whitehour.world;

import dev.hekzory.whitehour.WhiteHour;
import dev.hekzory.whitehour.journal.Journal;
import dev.hekzory.whitehour.journal.Observation;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Sneak and use in the air to signal. Using the lantern on blocks still places it. */
public final class WardLanternItem extends BlockItem {
    private static final AttachmentType<Signal> SIGNAL = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(WhiteHour.ID, "lantern_signal"), builder -> builder.syncWith(
                    StreamCodec.composite(ByteBufCodecs.VAR_LONG, Signal::start,
                            ByteBufCodecs.BOOL, Signal::offhand, Signal::new), AttachmentSyncPredicate.all()));

    WardLanternItem(Block block, Properties properties) {
        super(block, properties);
    }

    /** The hand and server clock travel with the tracked player, including late arrivals. */
    public record Signal(long start, boolean offhand) {
        private static final int TICKS = 60;
        private static final int SECOND_PULSE = 39;

        public InteractionHand hand() {
            return offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        }

        public float lift(long now, float partialTick) {
            float age = (now - start) + partialTick;
            float t = Math.clamp(Math.min(age, TICKS - age) / 7f, 0, 1);
            return t * t * (3 - 2 * t);
        }

        /** Two one-second swells on the same clock as the arm, even for a late observer. */
        public float pulse(long now, float partialTick) {
            float age = (now - start) + partialTick;
            float fromPeak = Math.min(Math.abs(age - 16), Math.abs(age - SECOND_PULSE));
            float t = Math.max(0, 1 - fromPeak / 10);
            return t * t * (3 - 2 * t);
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown() || player.isSpectator()) return InteractionResult.PASS;
        if (!level.isClientSide() && !player.hasAttached(SIGNAL)) {
            player.setAttached(SIGNAL, new Signal(level.getGameTime(), hand == InteractionHand.OFF_HAND));
        }
        // The arm has its own animation. A vanilla use swing would knock the lantern sideways.
        return InteractionResult.CONSUME;
    }

    public static Signal signal(Player player) {
        return player.getAttached(SIGNAL);
    }

    static void tick(ServerPlayer player) {
        Signal signal = signal(player);
        if (signal == null) return;
        long age = player.level().getGameTime() - signal.start();
        if (age >= Signal.TICKS || !player.isAlive()
                || player.isSpectator() || player.isUsingItem()
                || !(player.getItemInHand(signal.hand()).getItem() instanceof WardLanternItem)) {
            player.removeAttached(SIGNAL);
        } else if (age == Signal.SECOND_PULSE) {
            Journal.observe(player, Observation.SIGNAL);
        }
    }
}
