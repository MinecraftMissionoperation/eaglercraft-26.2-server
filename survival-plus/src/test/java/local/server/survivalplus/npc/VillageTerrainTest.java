package local.server.survivalplus.npc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VillageTerrainTest {
    @Test
    void choosesTheMedianSurfaceAndRejectsSteepSites() {
        assertEquals(65, VillageTerrain.level(new int[]{66, 62, 65, 64, 67}));
        assertNull(VillageTerrain.level(new int[]{60, 73}));
        assertNull(VillageTerrain.level(new int[]{}));
    }

    @Test
    void gradesTheCoreAndBlendsBackToTheOriginalSurface() {
        assertEquals(65, VillageTerrain.gradedHeight(59, 65, 20));
        assertEquals(65, VillageTerrain.gradedHeight(72, 65, 23));
        assertEquals(68, VillageTerrain.gradedHeight(71, 65, 26.5));
        assertEquals(71, VillageTerrain.gradedHeight(71, 65, 30));
        assertEquals(71, VillageTerrain.gradedHeight(71, 65, 40));
    }
}
