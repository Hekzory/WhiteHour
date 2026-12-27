package dev.hekzory.whitehour.illusion;

import dev.hekzory.whitehour.client.ClientFog;
import java.util.List;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

/** Independent histories for personal actions and nearby players. Playback cannot be recorded. */
public final class ActionRecorder {
    private record Container(Vec3 point, SoundEvent open, SoundEvent close, int deadline) {}

    private static final ActionMemory memory = new ActionMemory();
    private static final NearbyActions nearby = new NearbyActions();
    private static Container container;
    private static boolean opened;
    private static int clock;
    private static float distance = -1;
    private static boolean riding;

    private ActionRecorder() {}

    static void init() {
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
            if (enabled(player) && player.getMainHandItem().is(ItemTags.AXES) && state.is(BlockTags.MINEABLE_WITH_AXE)) {
                state.getSounds(level).breakSound().ifPresent(sound ->
                        memory.remember(clock, Vec3.atCenterOf(pos), sound.value(), false));
            }
        });
    }

    private static boolean enabled(LocalPlayer player) {
        return player != null && player == Minecraft.getInstance().player && player.isAlive()
                && !player.isSpectator() && ClientFog.sounds() && ClientFog.volume() > 0;
    }

    public static void observed(ClientboundSoundPacket packet) {
        Minecraft client = Minecraft.getInstance();
        if (clock > 0 && enabled(client.player) && ClientFog.current() != null
                && client.options.getFinalSoundSourceVolume(packet.getSource()) > 0) {
            nearby.receive(client.player, clock, packet);
        }
    }

    public static void shot(LocalPlayer player) {
        if (enabled(player)) memory.remember(clock, player.getEyePosition(), SoundEvents.ARROW_SHOOT, false);
    }

    public static void used(LocalPlayer player, BlockPos pos, BlockState before) {
        if (!enabled(player)) return;
        Vec3 point = Vec3.atCenterOf(pos);
        if (before.getBlock() instanceof ChestBlock chest) {
            container = new Container(point, chest.getOpenChestSound(), chest.getCloseChestSound(), clock + 40);
        } else if (before.is(Blocks.BARREL)) {
            container = new Container(point, SoundEvents.BARREL_OPEN, SoundEvents.BARREL_CLOSE, clock + 40);
        } else if (before.is(Blocks.ENDER_CHEST)) {
            container = new Container(point, SoundEvents.ENDER_CHEST_OPEN, SoundEvents.ENDER_CHEST_CLOSE, clock + 40);
        } else if (before.is(Blocks.BELL)) {
            memory.remember(clock, point, SoundEvents.BELL_BLOCK, false);
        } else if (before.hasProperty(BlockStateProperties.OPEN)) {
            BlockState after = player.level().getBlockState(pos);
            if (!after.is(before.getBlock())) return;
            boolean open = after.getValue(BlockStateProperties.OPEN);
            if (open == before.getValue(BlockStateProperties.OPEN)) return;
            SoundEvent sound;
            if (before.getBlock() instanceof DoorBlock door) {
                sound = open ? door.type().doorOpen() : door.type().doorClose();
            } else if (before.is(BlockTags.FENCE_GATES)) {
                sound = open ? SoundEvents.FENCE_GATE_OPEN : SoundEvents.FENCE_GATE_CLOSE;
            } else if (before.is(BlockTags.WOODEN_TRAPDOORS)) {
                sound = open ? SoundEvents.WOODEN_TRAPDOOR_OPEN : SoundEvents.WOODEN_TRAPDOOR_CLOSE;
            } else return;
            memory.remember(clock, point, sound, false);
        }
    }

    static void clear() {
        memory.clear();
        nearby.clear();
        clock = 0;
        container = null;
        opened = false;
        distance = -1;
    }

    static void tick(LocalPlayer player) {
        if (!enabled(player)) {
            if (clock != 0 || container != null || memory.collecting()) clear();
            return;
        }
        memory.advance(++clock);
        nearby.tick(player, clock);
        // Right-clicking a locked or obstructed chest also returns SUCCESS.
        // Wait for the server to actually open the menu before retaining the action.
        if (container != null) {
            if (!opened && clock > container.deadline) container = null;
            else if (opened != (player.containerMenu instanceof ChestMenu)) {
                opened = !opened;
                memory.remember(clock, container.point, opened ? container.open : container.close, false);
                if (!opened) container = null;
            }
        }

        boolean mounted = player.getVehicle() instanceof AbstractHorse;
        var walker = mounted ? player.getVehicle() : player;
        float next = walker.moveDist;
        boolean step = mounted == riding && distance >= 0 && next > Math.max(1, Math.ceil(distance));
        distance = next;
        riding = mounted;
        if (!step || !walker.onGround() || walker.isInLiquid()) return;
        if (mounted) {
            memory.remember(clock, walker.position(), SoundEvents.HORSE_STEP, false);
        } else if (memory.collecting() && !player.isPassenger() && !player.isDiscrete() && !player.getAbilities().flying) {
            @SuppressWarnings("deprecation") BlockPos support = player.getOnPosLegacy();
            Illusions.surfaceSound(player.level(), support).ifPresent(sound ->
                    memory.remember(clock, player.position(), sound.value(), true));
        }
    }

    static void replay(LocalPlayer player, RandomSource random, IllusionStats.Attempt event) {
        var result = nearby.replay(clock, memory, random.nextInt(4) == 0,
                beats -> queue(player, random, event, beats));
        if (result == ActionMemory.Replay.EMPTY) event.finish(IllusionStats.Outcome.NO_MEMORY);
        if (result == ActionMemory.Replay.BLOCKED) event.reject(IllusionStats.Outcome.TERRAIN);
    }

    private static boolean queue(LocalPlayer player, RandomSource random, IllusionStats.Attempt event,
                                 List<ActionMemory.Beat> beats) {
        double extent = 1;
        for (var beat : beats) extent = Math.max(extent, beat.offset().length());
        // Retain the path but keep the entire phrase in earshot and away from the listener.
        double scale = Math.min(1, 3 / extent);
        int side = random.nextBoolean() ? 1 : -1;
        var points = new Vec3[beats.size()];
        for (int angle : new int[]{120, -120, 165, -80}) {
            Vec3 direction = Vec3.directionFromRotation(0, player.getYRot() + side * angle);
            Vec3 origin = player.position().add(direction.scale(6));
            for (int i = 0; i < beats.size(); i++) {
                var beat = beats.get(i);
                points[i] = place(player.level(), origin.add(beat.offset().scale(scale)), beat, event);
                if (points[i] == null) break;
            }
            // Avoid losing half a phrase to an adjacent ward or cliff.
            if (points[points.length - 1] == null) continue;
            for (int i = 0; i < beats.size(); i++) {
                var beat = beats.get(i);
                Illusions.cue(5 + beat.delay(), points[i], beat.sound(), beat.step() ? 0.41f : 0.56f, 0.91f);
            }
            return true;
        }
        return false;
    }

    private static Vec3 place(Level level, Vec3 point, ActionMemory.Beat beat, IllusionStats.Attempt event) {
        BlockPos at = BlockPos.containing(point);
        if (!level.hasChunk(at.getX() >> 4, at.getZ() >> 4)) return null;
        boolean paddle = beat.sound() == SoundEvents.BOAT_PADDLE_WATER;
        for (int dy : new int[]{0, 1, -1, 2, -2}) {
            BlockPos feet = at.offset(0, dy, 0);
            BlockPos below = feet.below();
            var ground = level.getBlockState(below);
            if (paddle) {
                if (ground.getFluidState().getType().getFogType() != FogType.WATER) continue;
            } else if (!ground.isFaceSturdy(level, below, Direction.UP) && !ground.is(Blocks.DIRT_PATH)) continue;
            if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty() || !level.getFluidState(feet).isEmpty()) continue;
            Vec3 source = new Vec3(point.x, feet.getY() + (beat.step() || paddle ? 0.05 : 0.85), point.z);
            if (source.y < ClientFog.ceiling() && !ClientFog.nearLight(source)) return source;
            event.blocked();
        }
        return null;
    }
}
