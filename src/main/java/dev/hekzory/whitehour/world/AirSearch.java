package dev.hekzory.whitehour.world;

/**
 * Six-connected flood fill, bounded by the maximum distance mist travels
 * indoors. Only an opening to the outside matters, never the size of the room.
 * A server thread reuses the same queue between samples.
 */
final class AirSearch {
    enum Cell { CLOSED, AIR, OPEN_DOOR, OUTSIDE }
    enum Route { SEALED, DOOR, OPEN }

    @FunctionalInterface
    interface Room {
        Cell sample(int x, int y, int z);

        /** True only when no cell in this column through highestY can be OUTSIDE. */
        default boolean covered(int x, int z, int highestY) {
            return false;
        }
    }

    private final int depth;
    private final int width;
    private final int plane;
    private final int[] steps;
    private final int[] queue;
    private final int[] visited;
    private final int[] parent;
    private int opening;
    private int generation;

    AirSearch(int depth) {
        if (depth < 1 || depth > 24) throw new IllegalArgumentException("Invalid fog penetration depth");
        this.depth = depth;
        width = depth * 2 + 1;
        plane = width * width;
        steps = new int[] {1, -1, width, -width, plane, -plane};
        queue = new int[plane * width];
        visited = new int[queue.length];
        parent = new int[queue.length];
    }

    Route route(Room room) {
        opening = -1;
        return search(room, false);
    }

    // Read before the next search. For a breach this is the last covered
    // cell, for a door it is the threshold even if a porch extends beyond it.
    record Opening(int x, int y, int z) {}

    Opening opening() {
        return opening < 0 ? null : new Opening(opening % width - depth,
                (opening / width) % width - depth, opening / plane - depth);
    }

    private Cell sample(Room room, int index) {
        return room.sample(index % width - depth, (index / width) % width - depth, index / plane - depth);
    }

    private boolean opensOutside(Room room, int index) {
        for (int step : steps) {
            if (sample(room, index + step) == Cell.OUTSIDE) return true;
        }
        return false;
    }

    // Even an unobstructed path spends |x| + |z| steps reaching a column.
    // If the rest cannot clear its roof in any column, no door or breach can lead out.
    private boolean buried(Room room) {
        if (!room.covered(0, 0, depth)) return false;
        for (int x = -depth; x <= depth; x++) {
            int remaining = depth - Math.abs(x);
            for (int z = -remaining; z <= remaining; z++) {
                if (!room.covered(x, z, remaining - Math.abs(z))) return false;
            }
        }
        return true;
    }

    private Route search(Room room, boolean throughDoors) {
        if (++generation == 0) {
            java.util.Arrays.fill(visited, 0);
            generation++;
        }
        queue[0] = (1 + width + plane) * depth;
        visited[queue[0]] = generation;
        parent[queue[0]] = -1;
        int head = 0;
        int tail = 1;
        boolean foundDoor = false;
        boolean exteriorDoor = false;
        // Probe the height map only once, when a large fill starts to justify
        // the quadratic cost. Small rooms and open ground use the normal path.
        int threshold = Math.max(8, depth * depth);
        for (int distance = 0; head < tail; distance++) {
            if (head < threshold && tail >= threshold && distance < depth && !throughDoors
                    && !exteriorDoor && buried(room)) return Route.SEALED;
            int end = tail;
            while (head < end) {
                int index = queue[head++];
                Cell cell = sample(room, index);
                if (cell == Cell.OUTSIDE) {
                    opening = parent[index];
                    if (throughDoors) {
                        for (int i = opening; i >= 0; i = parent[i]) {
                            if (sample(room, i) == Cell.OPEN_DOOR) opening = i;
                        }
                    }
                    return Route.OPEN;
                }
                if (cell == Cell.CLOSED) continue;
                if (cell == Cell.OPEN_DOOR && !throughDoors) {
                    // Finish the room even with a clear exit. A breach overrides door grace.
                    if (distance < depth) {
                        foundDoor = true;
                        if (!exteriorDoor && opensOutside(room, index)) {
                            exteriorDoor = true;
                            opening = index;
                        }
                    }
                    continue;
                }
                // Coordinates on the cube's boundary always have distance >= depth.
                if (distance == depth) continue;
                for (int step : steps) {
                    int next = index + step;
                    if (visited[next] == generation) continue;
                    visited[next] = generation;
                    parent[next] = index;
                    queue[tail++] = next;
                }
            }
        }
        // Only indirect exits (e.g. a covered porch) need a second pass through doors.
        if (exteriorDoor) return Route.DOOR;
        return foundDoor && search(room, true) == Route.OPEN ? Route.DOOR : Route.SEALED;
    }

    /** Only the occupants of a previously sealed room get a short grace period. */
    static final class DoorGrace {
        private long lastSealed = -1;

        boolean protectedAt(Route route, long now, int graceTicks) {
            if (route == Route.SEALED) lastSealed = now;
            if (route == Route.OPEN) lastSealed = -1;
            return route == Route.SEALED || remaining(now, graceTicks) > 0;
        }

        int remaining(long now, int graceTicks) {
            return lastSealed < 0 ? 0 : (int) Math.max(0, graceTicks - (now - lastSealed));
        }
    }
}
