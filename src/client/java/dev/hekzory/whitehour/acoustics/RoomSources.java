package dev.hekzory.whitehour.acoustics;

import dev.hekzory.whitehour.client.ClientFog;
import dev.hekzory.whitehour.render.RoomMist;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Trace only playing sources on the client thread. The audio thread sees just block keys and paths. */
final class RoomSources {
    private static final int LIMIT = 48;
    private static final int RANGE = 24;
    private final Set<SoundInstance> active = Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile Map<Long, RoomPath> paths = new ConcurrentHashMap<>();

    static BlockPos opening(ClientLevel level, Vec3 ear) {
        BlockPos at = ClientFog.opening();
        return ClientFog.roomAcoustics() && at != null && RoomMist.isOpening(level, ear, at) ? at : null;
    }

    void start(ClientLevel level, Vec3 ear, SoundInstance sound) {
        if (active.size() >= LIMIT || sound.isRelative() || sound.getAttenuation() != SoundInstance.Attenuation.LINEAR
                || !nearby(ear, sound)) return;
        switch (MistSound.classify(sound.getIdentifier(), sound.getSource(), true)) {
            case STEP, WORLD, ANIMAL -> {
                if (active.add(sound)) sample(level, ear, sound, paths);
            }
            default -> {}
        }
    }

    void refresh(Minecraft client, Vec3 ear) {
        if (active.isEmpty()) return;
        active.removeIf(sound -> !nearby(ear, sound) || !client.getSoundManager().isActive(sound));
        var next = new ConcurrentHashMap<Long, RoomPath>();
        for (var sound : active) sample(client.level, ear, sound, next);
        paths = next;
    }

    private static boolean nearby(Vec3 ear, SoundInstance sound) {
        return ear.distanceToSqr(sound.getX(), sound.getY(), sound.getZ()) <= RANGE * RANGE;
    }

    private static void sample(ClientLevel level, Vec3 ear, SoundInstance sound, Map<Long, RoomPath> paths) {
        Vec3 point = new Vec3(sound.getX(), sound.getY(), sound.getZ());
        BlockPos at = BlockPos.containing(point);
        if (paths.containsKey(at.asLong())) return;
        var chunk = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
        if (chunk == null) return;
        boolean outside = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()) <= at.getY();
        paths.put(at.asLong(), RoomPath.trace(ear, point, outside, pos -> {
            var section = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (section == null) return RoomPath.WALL;
            var state = section.getBlockState(pos);
            if (state.isAir()) return RoomPath.CLEAR;
            if (state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE) || state.is(Blocks.TINTED_GLASS)
                    || state.getBlock() instanceof StainedGlassBlock || state.getBlock() instanceof StainedGlassPaneBlock) {
                return RoomPath.GLASS;
            }
            if (state.getValueOrElse(BlockStateProperties.OPEN, false)) return RoomPath.CLEAR;
            return state.getCollisionShape(section, pos).clip(ear, point, pos) != null ? RoomPath.WALL : RoomPath.CLEAR;
        }));
    }

    float damping(MistSound sound, Vec3 point, float strength, float outside, boolean open) {
        return switch (sound) {
            case RAIN, BACKGROUND -> Math.max(outside, strength * (open ? 0.51f : 0.80f));
            case STEP, WORLD, ANIMAL -> paths.getOrDefault(BlockPos.containing(point).asLong(), RoomPath.OPENING)
                    .damping(strength, outside);
            default -> outside;
        };
    }
}
