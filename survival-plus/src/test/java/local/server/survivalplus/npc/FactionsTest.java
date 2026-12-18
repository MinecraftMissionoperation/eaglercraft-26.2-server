package local.server.survivalplus.npc;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FactionsTest {
    @Test
    void standingCountsEachCompletedRequestOnce() {
        assertEquals(30, Factions.points(List.of("logs", "logs", "waystone", "scene_lanterns")));
        assertEquals(0, Factions.points(List.of()));
        assertEquals(0, Factions.rank(9));
        assertEquals(1, Factions.rank(10));
        assertEquals(2, Factions.rank(20));
        assertEquals(3, Factions.rank(30));
    }
}
