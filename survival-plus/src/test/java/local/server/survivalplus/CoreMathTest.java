package local.server.survivalplus;

import local.server.survivalplus.anim.RigTestAccess;
import local.server.survivalplus.skills.Skills;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CoreMathTest {
    @Test
    void skillLevelsRoundTrip() {
        assertEquals(0, Skills.levelFor(0));
        for (int level = 1; level <= Skills.MAX_LEVEL; level++) {
            assertEquals(level, Skills.levelFor(Skills.xpFor(level)), "level " + level);
            assertEquals(level - 1, Skills.levelFor(Skills.xpFor(level) - 1), "just below level " + level);
        }
        assertEquals(Skills.MAX_LEVEL, Skills.levelFor(Long.MAX_VALUE / 2));
    }

    @Test
    void animationInterpolatesAndLoops() {
        // A bone moving 0 -> 2 blocks up over 1s, eased (smoothstep: midpoint stays at half).
        assertEquals(1.0, RigTestAccess.sampleY(0.5, false), 1e-9);
        assertEquals(2.0, RigTestAccess.sampleY(5.0, false), 1e-9);  // clamps when not looping
        assertEquals(1.0, RigTestAccess.sampleY(2.5, true), 1e-9);   // wraps when looping (2.5 % 2 = 0.5)
        assertEquals(0.0, RigTestAccess.sampleY(0.0, true), 1e-9);
    }
}
