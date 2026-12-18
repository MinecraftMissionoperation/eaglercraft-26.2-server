package local.server.survivalplus;

import local.server.survivalplus.travel.Compass;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompassTest {
    @Test
    void directionsUseMinecraftCoordinates() {
        assertEquals("north", Compass.direction(0, -1));
        assertEquals("northeast", Compass.direction(1, -1));
        assertEquals("east", Compass.direction(1, 0));
        assertEquals("southeast", Compass.direction(1, 1));
        assertEquals("south", Compass.direction(0, 1));
        assertEquals("southwest", Compass.direction(-1, 1));
        assertEquals("west", Compass.direction(-1, 0));
        assertEquals("northwest", Compass.direction(-1, -1));
        assertEquals("north", Compass.direction(-0.1, -1));
    }
}
