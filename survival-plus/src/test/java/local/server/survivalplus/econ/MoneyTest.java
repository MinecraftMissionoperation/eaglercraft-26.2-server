package local.server.survivalplus.econ;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {
    @Test
    void rejectsNegativeAndOverflowingCredits() {
        assertTrue(Money.canAdd(20, 30));
        assertTrue(Money.canAdd(Long.MAX_VALUE - 1, 1));
        assertFalse(Money.canAdd(Long.MAX_VALUE, 1));
        assertFalse(Money.canAdd(0, -1));
        assertFalse(Money.canAdd(-1, 1));
    }
}
