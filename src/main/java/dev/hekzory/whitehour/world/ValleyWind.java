package dev.hekzory.whitehour.world;

/** Local wind response on a filtered height field. Rebuilt only after a terrain or wind change. */
public final class ValleyWind {
    private ValleyWind() {}

    public static double angle(int seed) {
        return Math.atan2(1, 2) + seed * Math.TAU / 65536;
    }

    /** RGBA channels measure upwind shelter, downwind obstruction and the two side walls. */
    public static byte[] currents(byte[] terrain, int side, int seed) {
        byte[] response = new byte[terrain.length];
        double wind = angle(seed);
        // Positive lattice displacement in the shader means air arrives from +wind.
        for (int channel = 0; channel < 4; channel++) {
            double axis = wind + switch (channel) {
                case 0 -> 0;
                case 1 -> Math.PI;
                case 2 -> Math.PI / 2;
                default -> -Math.PI / 2;
            };
            for (int distance = 1; distance <= 5; distance += 2) {
                int dx = (int) Math.round(distance * Math.cos(axis));
                int dz = (int) Math.round(distance * Math.sin(axis));
                int offset = 4 * (dz * side + dx);
                int weight = distance == 1 ? 30 : distance == 3 ? 20 : 13;
                for (int z = Math.max(0, -dz); z < Math.min(side, side - dz); z++) {
                    int i = 4 * (z * side + Math.max(0, -dx));
                    int end = 4 * (z * side + Math.min(side, side - dx));
                    for (; i < end; i += 4) {
                        if (terrain[i + 3] == 0 || terrain[i + offset + 3] == 0) continue;
                        int rise = surface(terrain, i + offset) - surface(terrain, i);
                        response[i + channel] += (byte) (weight * Math.clamp(rise - 1, 0, 4));
                    }
                }
            }
        }
        return response;
    }

    // A bridge carries its deck height and the depth down to the actual water surface.
    private static int surface(byte[] terrain, int i) {
        int depth = terrain[i + 2] & 255;
        return depth > 0 && depth < 255 ? (terrain[i] & 255) - depth : terrain[i + 1] & 255;
    }
}
