package dev.hekzory.whitehour.client;

import dev.hekzory.whitehour.MistPattern;
import dev.hekzory.whitehour.acoustics.MistAcoustics;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Sparse, local sounds. Each layer has its own clock and at most one voice in the current world. */
enum MistAmbience {
    WIND("wind", 13, 30, 0.39f),
    DEEP("deep", 24, 55, 0.33f),
    LEAVES("leaves", 14, 33, 0.42f),
    GRASS("grass", 13, 35, 0.42f),
    TIMBER("timber", 33, 85, 0.40f),
    WATER("water", 12, 31, 0.42f),
    DRIP("drip", 8, 24, 0.35f),
    BIRD("bird", 8, 22, 0.41f);

    private static final MistAmbience[] LAYERS = values();
    private static Voice draft;
    private static int retry;
    private final SoundEvent sound;
    private final int shortest;
    private final int longest;
    private final float gain;
    private int delay;
    private Voice voice;

    MistAmbience(String name, int minSeconds, int maxSeconds, float gain) {
        this.sound = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("whitehour", name));
        this.shortest = minSeconds * 20;
        this.longest = maxSeconds * 20;
        this.gain = gain;
    }

    static void clear(Minecraft client) {
        if (draft != null) client.getSoundManager().stop(draft);
        draft = null;
        retry = 0;
        for (MistAmbience layer : LAYERS) {
            if (layer.voice != null) client.getSoundManager().stop(layer.voice);
            layer.voice = null;
            layer.delay = 0;
        }
    }

    // Leave the last five seconds of the standard warning quiet. Only our own sounds fade.
    static float hush(float warning) {
        return Math.clamp((115 - warning * 120) / 8, 0, 1);
    }

    static void tick(Minecraft client, float warning, boolean warded) {
        var level = client.level;
        float mist = ClientFog.strength();
        float dew = ClientFog.afterglow();
        float retreat = ClientFog.retreatProgress();
        float air = ClientFog.sheltered() ? 0.22f : 1;
        float volume = ClientFog.volume() * air * hush(warning);
        BlockPos opening = warded || !ClientFog.roomAcoustics() ? null : MistAcoustics.opening();
        doorway(client, opening, mist * ClientFog.volume() * hush(warning) * WIND.gain * WIND.weight(ClientFog.pattern()));
        float birds = warning >= 0 ? Math.max(0, 1 - 4 * warning)
                : Math.max(dew, Math.clamp((retreat - 0.5f) * 2, 0, 1));
        if (!level.isBrightOutside() || level.isRaining()) birds = 0;
        for (MistAmbience layer : LAYERS) {
            float strength = switch (layer) {
                case BIRD -> birds;
                case DRIP -> Math.max(mist, Math.max(dew, retreat));
                case WIND -> warded || opening != null ? 0 : mist;
                case DEEP -> ClientFog.exposure();
                default -> mist;
            };
            layer.advance(client, strength * volume * layer.gain * layer.weight(ClientFog.pattern()));
        }
    }

    // Let the same wind swell at the threshold during door grace, then fade in place on closure.
    private static void doorway(Minecraft client, BlockPos opening, float target) {
        var manager = client.getSoundManager();
        if (retry > 0) retry--;
        if (draft != null && !manager.isActive(draft)) draft = null;
        if (opening == null || target <= 0) {
            if (draft != null) draft.target = 0;
            return;
        }
        Vec3 point = Vec3.atCenterOf(opening);
        if (draft != null) {
            draft.move(point);
            draft.target = target;
        } else if (retry == 0) {
            draft = new Voice(WIND.sound, point, target * 0.1f, 0.95f);
            draft.target = target;
            draft.loop();
            manager.play(draft);
            retry = 20;
        }
    }

    private float weight(MistPattern pattern) {
        return switch (pattern) {
            case NORMAL -> this == DEEP ? 0.38f : 1;
            case LOW -> switch (this) {
                case GRASS, WATER, DRIP -> 1.4f;
                case WIND -> 0.48f;
                case DEEP -> 0;
                default -> 1;
            };
            case WINDY -> this == WIND || this == LEAVES ? 1.65f : this == DEEP ? 0 : 1;
            case STILL -> this == DRIP || this == BIRD ? 0.72f : 0.10f;
            case DEEP -> this == DEEP ? 1.5f : this == WIND ? 0.65f : 1;
        };
    }

    private void advance(Minecraft client, float target) {
        var manager = client.getSoundManager();
        if (voice != null) {
            voice.target = target;
            if (!manager.isActive(voice)) voice = null;
        }
        if (target <= 0) {
            delay = 0;
            return;
        }
        var random = ThreadLocalRandom.current();
        if (delay == 0) delay = random.nextInt(14, this == WIND || this == BIRD ? 60 : 170);
        if (--delay > 0) return;

        // Sample only on a due stroke. A missed habitat retries after a few seconds.
        Vec3 point = find(client.level, client.player.blockPosition(), random);
        if (point == null || voice != null) {
            delay = random.nextInt(65, 145);
            return;
        }
        voice = new Voice(sound, point, target, random.nextFloat(0.90f, 1.09f));
        manager.play(voice);
        delay = random.nextInt(shortest, longest);
        if (this == WIND && ClientFog.pattern() == MistPattern.WINDY) delay = 220 + delay / 4;
        if (ClientFog.pattern() == MistPattern.STILL) delay *= 2;
    }

    private Vec3 find(ClientLevel level, BlockPos at, ThreadLocalRandom random) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean air = this == WIND || this == DEEP;
        for (int attempt = 0; attempt < (air ? 4 : 20); attempt++) {
            double angle = this == WIND ? Math.atan2(1, 2) + ClientFog.windSeed() * Math.TAU / 65536
                    + random.nextDouble(-0.49, 0.49) : random.nextDouble(Math.TAU);
            double distance = random.nextDouble(2, 8);
            int x = at.getX() + (int) Math.round(distance * Math.cos(angle));
            int z = at.getZ() + (int) Math.round(distance * Math.sin(angle));
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            for (int dy = air ? 2 : 7; dy >= (air ? 1 : -3); dy--) {
                pos.set(x, at.getY() + dy, z);
                var state = chunk.getBlockState(pos);
                if (state.isAir() != air) continue;
                boolean match = switch (this) {
                    case WIND, DEEP -> true;
                    case BIRD, LEAVES -> state.is(BlockTags.LEAVES);
                    case GRASS -> state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS);
                    case WATER -> state.is(Blocks.WATER) && chunk.getBlockState(pos.above()).isAir();
                    case TIMBER -> state.is(BlockTags.PLANKS) || state.is(BlockTags.WOODEN_SLABS)
                            || state.is(BlockTags.WOODEN_STAIRS) || state.is(BlockTags.WOODEN_FENCES);
                    case DRIP -> dy > 1 && chunk.getBlockState(pos.below()).isAir()
                            && (state.is(BlockTags.LEAVES) || (!state.getCollisionShape(chunk, pos).isEmpty()
                            && level.canSeeSky(pos.above())));
                };
                if (match && level.getBrightness(LightLayer.SKY, pos.above()) > 0) {
                    return Vec3.atCenterOf(pos).add(0, this == DRIP ? -0.65 : air ? 0 : 0.55, 0);
                }
            }
        }
        return null;
    }

    private static final class Voice extends AbstractTickableSoundInstance {
        private float target;

        Voice(SoundEvent sound, Vec3 point, float gain, float pitch) {
            super(sound, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            move(point);
            volume = target = gain;
            this.pitch = pitch;
        }

        void loop() { looping = true; }

        void move(Vec3 point) {
            x = point.x;
            y = point.y;
            z = point.z;
        }

        @Override public void tick() {
            volume += (target - volume) * 0.22f;
            if (target <= 0 && volume < 0.001f) stop();
        }
    }
}
