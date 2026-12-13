package dev.hekzory.capture;

import com.google.gson.Gson;
import dev.hekzory.whitehour.illusion.Illusions;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Drive the real step history and read the queued sounds before the next game tick. */
public final class EchoCapture {
    private record Beat(int tick, String sound) {}
    private record Trace(List<Beat> input, List<Beat> echo) {}
    private static final int[] TICKS = {0, 7, 15, 23};

    private EchoCapture() {}

    public static void capture(Minecraft game, boolean baseline) throws ReflectiveOperationException, IOException {
        int now = field(Illusions.class, "time").getInt(null);
        Object history = null;
        try {
            history = Objects.requireNonNull(field(Illusions.class, "echo").get(null));
        } catch (NoSuchFieldException missing) {
            if (!baseline) throw missing; // Alpha.3 only sampled the ground behind the listener.
        }

        List<Beat> input = new ArrayList<>();
        for (int i = 0; i < TICKS.length; i++) {
            BlockPos pos = support(i);
            var surface = game.level.getBlockState(pos);
            if (!surface.is(i < 2 ? Blocks.OAK_PLANKS : Blocks.GRAVEL)) {
                throw new IllegalStateException("Missing echo surface at " + pos);
            }
            SoundEvent sound = surface.getSounds(game.level).stepSound().orElseThrow().value();
            input.add(new Beat(TICKS[i], sound.location().toString()));
        }
        if (history != null) walk(game.level, history, now);

        var pending = (List<?>) field(Illusions.class, "pending").get(null);
        pending.clear();
        Illusions.trigger("footsteps");
        List<Beat> echo = new ArrayList<>();
        for (Object cue : pending) {
            int due = field(cue.getClass(), "due").getInt(cue);
            SoundEvent sound = (SoundEvent) field(cue.getClass(), "sound").get(cue);
            echo.add(new Beat(due - now, sound.location().toString()));
        }
        String gravel = input.getLast().sound();
        var expected = history == null
                ? List.of(new Beat(5, gravel), new Beat(12, gravel), new Beat(19, gravel))
                : input.stream().map(beat -> new Beat(5 + beat.tick(), beat.sound())).toList();
        if (!echo.equals(expected)) throw new IllegalStateException("Expected " + expected + ", got " + echo);
        Files.writeString(Path.of("echo-trace.json"), new Gson().toJson(new Trace(input, echo)));
    }

    private static BlockPos support(int step) { return new BlockPos(0, 69, -8 + 2 * step); }

    // Sample the staged path without moving the networked player or waiting for the audio device.
    private static void walk(Level level, Object history, int now) throws ReflectiveOperationException {
        Method advance = method(history.getClass(), "advance", int.class, float.class);
        Method remember = method(history.getClass(), "remember", int.class, SoundEvent.class);
        Method surface = method(Illusions.class, "surfaceSound", Level.class, BlockPos.class);
        method(history.getClass(), "clear").invoke(history);
        int start = now - TICKS[TICKS.length - 1] - 3;
        advance.invoke(history, start - 1, 0.9f);
        for (int i = 0; i < TICKS.length; i++) {
            int tick = start + TICKS[i];
            if (!(boolean) advance.invoke(history, tick, 1.1f + i)) {
                throw new IllegalStateException("Missing footfall " + i);
            }
            var sound = (Optional<?>) surface.invoke(null, level, support(i));
            remember.invoke(history, tick, ((Holder<?>) sound.orElseThrow()).value());
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... types) throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
