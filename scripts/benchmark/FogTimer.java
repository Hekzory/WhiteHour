package dev.hekzory.capture;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.device.GpuDevice;
import java.util.ArrayList;
import java.util.List;

/** Optional Vulkan timestamps. Never submit the encoder or wait for the GPU. */
public final class FogTimer {
    private static final boolean ENABLED = Boolean.getBoolean("capture.gpu");
    private static final int SLOTS = 8;
    private static final long[] pending = new long[SLOTS];
    private static final List<Double> samples = new ArrayList<>();
    private static GpuQueryPool pool;
    private static CommandEncoder active;
    private static long generation = 1;
    private static int slot;
    private static boolean measuring;

    private FogTimer() {}

    public static void begin(GpuDevice device, CommandEncoder encoder) {
        if (!ENABLED || !measuring || device.getDeviceInfo().timestampPeriod() <= 0) return;
        if (pool == null) pool = device.createTimestampQueryPool(SLOTS * 2);
        // Only read a pair after a complete trip around the ring. A busy slot
        // stays pending. Never attribute a previous scene's work to this one.
        slot = (slot + 1) % SLOTS;
        if (pending[slot] != 0) {
            var pair = pool.getValues(slot * 2, 2);
            if (pair[0].isEmpty() || pair[1].isEmpty()) return;
            long ticks = pair[1].getAsLong() - pair[0].getAsLong();
            if (pending[slot] == generation && ticks > 0) {
                samples.add(ticks * (double) device.getDeviceInfo().timestampPeriod() / 1e6);
            }
        }
        active = encoder;
        encoder.writeTimestamp(pool, slot * 2);
    }

    public static void end() {
        if (active == null) return;
        active.writeTimestamp(pool, slot * 2 + 1);
        pending[slot] = generation;
        active = null;
    }

    static void start() {
        generation++;
        samples.clear();
        measuring = true;
    }

    static List<Double> finish() {
        measuring = false;
        return samples;
    }

    static void close() {
        if (pool != null) pool.close();
    }
}
