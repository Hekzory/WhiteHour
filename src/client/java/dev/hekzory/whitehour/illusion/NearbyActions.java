package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.NameVisibility;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Only vanilla sound notifications from the server. Client-side echoes never reach this queue. */
final class NearbyActions {
    private static final int RANGE_SQUARED = 12 * 12;
    private static final Set<SoundEvent> USE = Set.of(
            SoundEvents.FENCE_GATE_OPEN, SoundEvents.FENCE_GATE_CLOSE,
            SoundEvents.WOODEN_DOOR_OPEN, SoundEvents.WOODEN_DOOR_CLOSE,
            SoundEvents.WOODEN_TRAPDOOR_OPEN, SoundEvents.WOODEN_TRAPDOOR_CLOSE,
            SoundEvents.AXE_STRIP.value(), SoundEvents.AXE_SCRAPE.value(),
            SoundEvents.SHOVEL_FLATTEN.value(), SoundEvents.HOE_TILL.value());

    private enum Kind { USE_BLOCK, SHOT, STEP, HOOF, PADDLE }
    private record Heard(int tick, Kind kind, Vec3 point, SoundEvent sound) {}

    private final ArrayDeque<Heard> pending = new ArrayDeque<>();
    private final WitnessMemory history = new WitnessMemory();

    void clear() {
        pending.clear();
        history.clear();
    }

    void receive(LocalPlayer listener, int now, ClientboundSoundPacket packet) {
        if (pending.size() >= 24 || packet.getVolume() <= 0 || listener.level().players().size() < 2) return;
        SoundEvent sound = packet.getSound().value();
        Kind kind = identify(packet.getSource(), sound);
        if (kind == null || (kind == Kind.STEP && !history.collecting() && pending.isEmpty())) return;
        Vec3 point = new Vec3(packet.getX(), packet.getY(), packet.getZ());
        if (listener.distanceToSqr(point) <= RANGE_SQUARED) pending.addLast(new Heard(now, kind, point, sound));
    }

    private static Kind identify(SoundSource source, SoundEvent sound) {
        if (source == SoundSource.BLOCKS && USE.contains(sound)) return Kind.USE_BLOCK;
        if (source == SoundSource.PLAYERS) {
            if (sound == SoundEvents.ARROW_SHOOT || sound == SoundEvents.CROSSBOW_SHOOT) return Kind.SHOT;
            var id = sound.location();
            if (id.getNamespace().equals("minecraft") && id.getPath().startsWith("block.")
                    && id.getPath().endsWith(".step")) return Kind.STEP;
        }
        if (sound == SoundEvents.HORSE_STEP || sound == SoundEvents.HORSE_STEP_WOOD
                || sound == SoundEvents.HORSE_GALLOP) return Kind.HOOF;
        if (sound == SoundEvents.BOAT_PADDLE_WATER) return Kind.PADDLE;
        return null;
    }

    void tick(LocalPlayer listener, int now) {
        history.advance(now);
        // The sound of a gate arrives just before the hand swing identifying its user.
        while (!pending.isEmpty() && now - pending.getFirst().tick >= 2) {
            Heard heard = pending.removeFirst();
            RemotePlayer actor = performer(listener, heard);
            if (actor != null) history.remember(now, actor.getId(), heard.point, heard.sound, heard.kind == Kind.STEP);
        }
    }

    private static RemotePlayer performer(LocalPlayer listener, Heard heard) {
        // Position-only packets carry no actor. Reject overlapping sources, even if one is hidden.
        Player match = null;
        for (Player candidate : listener.level().players()) {
            if (!matches(candidate, heard)) continue;
            if (match != null) return null;
            match = candidate;
        }
        if (!(match instanceof RemotePlayer player) || !player.isAlive() || player.isSpectator()
                || player.isInvisible() || player.isDiscrete() || player.isSilent() || NameVisibility.isHidden(player)
                || listener.distanceToSqr(player) > RANGE_SQUARED || !listener.hasLineOfSight(player)) return null;
        return player;
    }

    private static boolean matches(Player actor, Heard heard) {
        Vec3 point = heard.point;
        return switch (heard.kind) {
            case USE_BLOCK -> {
                if (!actor.isSwinging() || actor.distanceToSqr(point) > 6 * 6) yield false;
                Vec3 eye = actor.getEyePosition();
                Vec3 end = eye.add(actor.getViewVector(1).scale(actor.blockInteractionRange()));
                yield new AABB(BlockPos.containing(point)).inflate(0.1).clip(eye, end).isPresent();
            }
            case SHOT -> actor.distanceToSqr(point) <= 1 && (actor.isHolding(Items.BOW) || actor.isHolding(Items.CROSSBOW));
            case STEP -> !actor.isPassenger() && actor.distanceToSqr(point) <= 1;
            case HOOF -> actor.getVehicle() instanceof AbstractHorse horse && horse.getControllingPassenger() == actor
                    && horse.distanceToSqr(point) <= 2 * 2;
            case PADDLE -> actor.getVehicle() instanceof AbstractBoat boat && boat.getControllingPassenger() == actor
                    && boat.distanceToSqr(point) <= 2 * 2;
        };
    }

    ActionMemory.Replay replay(int now, ActionMemory own, boolean preferWitness,
                               Predicate<List<ActionMemory.Beat>> queue) {
        return history.replay(now, own, preferWitness, queue);
    }
}
