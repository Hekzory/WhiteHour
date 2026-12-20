package dev.hekzory.capture;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.device.GpuDevice;
import java.util.ArrayList;
import java.util.List;

/** Optional Vulkan timestamps. Never submit the encoder or wait for the GPU. */
public final class RenderTimer {
    public static final RenderTimer FOG = new RenderTimer();
    public static final RenderTimer FRAME = new RenderTimer();
    private static final boolean ENABLED = Boolean.getBoolean("capture.gpu");
    private static final int SLOTS = 8;
    private final long[] pending = new long[SLOTS];
    private final List<Double> samples = new ArrayList<>();
    private GpuQueryPool pool;
    private CommandEncoder active;
    private long generation = 1;
    private int slot;
    private boolean measuring;

    private RenderTimer() {}

    private long started;
    private final List<Double> cpu = new ArrayList<>();

    public void beginFrame(GpuDevice device) {
        if (!measuring) return;
        started = System.nanoTime();
        if (ENABLED) begin(device, device.createCommandEncoder());
    }

    public void endFrame() {
        if (!measuring) return;
        end();
        cpu.add((System.nanoTime() - started) / 1e6);
    }

    List<Double> renderTimes() { return cpu; }

    public void begin(GpuDevice device, CommandEncoder encoder) {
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

    public void end() {
        if (active == null) return;
        active.writeTimestamp(pool, slot * 2 + 1);
        pending[slot] = generation;
        active = null;
    }

    void start() {
        generation++;
        samples.clear();
        cpu.clear();
        measuring = true;
    }

    List<Double> finish() {
        measuring = false;
        return samples;
    }

    void close() {
        if (pool != null) pool.close();
    }
}
