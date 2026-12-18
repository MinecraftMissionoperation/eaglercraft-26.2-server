package local.server.survivalplus.npc;

import java.util.Arrays;

/** Height calculations shared by village site validation and grading. */
final class VillageTerrain {
    static final int MAX_CORE_RELIEF = 12;
    static final int CORE_RADIUS = 23;
    static final int EDGE_RADIUS = 30;

    private VillageTerrain() {}

    static Integer level(int[] coreHeights) {
        if (coreHeights.length == 0) return null;
        int[] sorted = coreHeights.clone();
        Arrays.sort(sorted);
        if (sorted[sorted.length - 1] - sorted[0] > MAX_CORE_RELIEF) return null;
        return sorted[sorted.length / 2];
    }

    static int gradedHeight(int original, int level, double distance) {
        if (distance <= CORE_RADIUS) return level;
        if (distance >= EDGE_RADIUS) return original;
        double t = (distance - CORE_RADIUS) / (EDGE_RADIUS - CORE_RADIUS);
        double weight = 1 - t * t * (3 - 2 * t);
        return (int) Math.round(original + (level - original) * weight);
    }
}
