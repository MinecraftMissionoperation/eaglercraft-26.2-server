package local.server.survivalplus.travel;

/** Horizontal compass directions, with north along negative Z. */
public final class Compass {
    private static final String[] DIRECTIONS = {
            "north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"
    };

    private Compass() { }

    public static String direction(double dx, double dz) {
        int sector = (int) Math.round(Math.toDegrees(Math.atan2(dx, -dz)) / 45);
        return DIRECTIONS[Math.floorMod(sector, DIRECTIONS.length)];
    }
}
