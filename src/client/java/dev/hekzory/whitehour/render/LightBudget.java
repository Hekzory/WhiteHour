package dev.hekzory.whitehour.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;

/** Keep a few free slots so that changing the last selected lamp isn't a hard cut. */
final class LightBudget {
    static final int LIMIT = 24;
    static final int STEADY = 18;
    private static final float STEP = 0.2f;
    private record Entry(LocalLights light, float gain) {}
    private final Map<Vec3, Entry> active = new HashMap<>();

    void clear() {
        active.clear();
    }

    // Leave three blocks of slack for the cached search centre on both axes.
    static float range(Vec3 offset) {
        float distance = Math.clamp((29 - (float) offset.length()) / 7, 0, 1);
        float height = Math.clamp((12 - (float) Math.abs(offset.y)) / 4, 0, 1);
        return distance * height;
    }

    private double rank(LocalLights light, Vec3 eye) {
        // A window can cover dozens of blocks. Favour the flames themselves
        // and make a challenger get closer before it displaces a steady light.
        double distance = light.center().distanceTo(eye);
        if (light.radius() == 2.6f) distance += 5;
        var old = active.get(light.center());
        return distance - (old == null ? 0 : old.gain * 2);
    }

    void select(List<LocalLights> placed, Vec3 eye, List<LocalLights> output) {
        if (placed.isEmpty() && active.isEmpty()) return;
        int count = Math.max(0, STEADY - output.size());
        if (placed.size() > count) {
            placed.sort(Comparator.comparingDouble(light -> rank(light, eye)));
        }
        var next = new HashMap<Vec3, Entry>();
        for (int i = 0; i < Math.min(count, placed.size()); i++) {
            var light = placed.get(i);
            Vec3 key = light.center();
            var old = active.remove(key);
            float from = old == null ? 0 : old.gain;
            float target = range(key.subtract(eye));
            float gain = Math.clamp(target, Math.max(0, from - STEP), Math.min(1, from + STEP));
            if (from == 0 && gain == 0) continue;
            next.put(key, new Entry(light, gain));
            output.add(light.fade(from, gain));
        }
        // Keep the brightest retiring sources if a camera cut changes the whole list.
        if (!active.isEmpty()) {
            var retired = new ArrayList<>(active.values());
            retired.sort(Comparator.comparingDouble(Entry::gain).reversed());
            for (var entry : retired) {
                if (output.size() == LIMIT) break;
                if (entry.gain <= 0 || entry.light.center().distanceToSqr(eye) > 32 * 32) continue;
                float gain = Math.max(0, entry.gain - STEP);
                output.add(entry.light.fade(entry.gain, gain));
                if (gain > 0) next.put(entry.light.center(), new Entry(entry.light, gain));
            }
        }
        active.clear();
        active.putAll(next);
    }
}
