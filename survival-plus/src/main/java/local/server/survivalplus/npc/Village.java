package local.server.survivalplus.npc;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Uses only blocks that exist in 1.8, so browser clients see them unchanged. Builds Sakura Village once: a plaza with a fountain and blossom trees, ringed by six cottages. */
final class Village {
    static final int HOUSES = 6;
    static final int RADIUS = 18;
    private static final int CLEAR = 30;

    private Village() {
    }

    /** Returns the door-front location of each cottage, then the plaza spot for the guide. */
    static List<Location> homes(Location origin) {
        List<Location> out = new ArrayList<>();
        for (int i = 0; i < HOUSES; i++) {
            Vector dir = dir(i);
            Location door = origin.clone().add(dir.clone().multiply(RADIUS - 4.5));
            door.setDirection(dir.clone().multiply(-1));
            out.add(door);
        }
        Location plaza = origin.clone().add(3.5, 0, 0.5);
        plaza.setYaw(90);
        out.add(plaza);
        return out;
    }

    private static Vector dir(int i) {
        double a = Math.PI * 2 * i / HOUSES;
        return new Vector(Math.cos(a), 0, Math.sin(a));
    }

    /** Finds ungenerated dry ground so the village cannot overwrite existing builds. */
    static CompletableFuture<Location> build(World w, Plugin plugin) {
        Location spawn = w.getSpawnLocation();
        Location site = findUnexploredSite(w, spawn);
        if (site == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "No unexplored village site found. Explore farther or configure a suitable site before rebuilding."));
        }
        int ox = site.getBlockX();
        int oz = site.getBlockZ();
        // Load (and generate) the area off the main thread first, then build in one go on it.
        List<CompletableFuture<?>> chunks = new ArrayList<>();
        for (int cx = (ox - CLEAR) >> 4; cx <= (ox + CLEAR) >> 4; cx++) {
            for (int cz = (oz - CLEAR) >> 4; cz <= (oz + CLEAR) >> 4; cz++) {
                chunks.add(w.getChunkAtAsync(cx, cz));
            }
        }
        CompletableFuture<Location> done = new CompletableFuture<>();
        CompletableFuture.allOf(chunks.toArray(CompletableFuture[]::new)).whenComplete((unused, error) -> {
            if (error != null) {
                done.completeExceptionally(error);
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    done.complete(buildAt(w, ox, oz));
                } catch (RuntimeException failure) {
                    done.completeExceptionally(failure);
                }
            });
        });
        return done;
    }

    private static Location findUnexploredSite(World w, Location spawn) {
        // Biome lookup reads the biome source without generating chunks.
        for (int distance : new int[]{128, 512, 1024, 2048, 4096, 8192, 16384}) {
            for (int direction = 0; direction < 8; direction++) {
                double angle = direction * Math.PI / 4;
                Location probe = spawn.clone().add(Math.round(Math.cos(angle) * distance), 0,
                        Math.round(Math.sin(angle) * distance));
                var found = w.locateNearestBiome(probe, 128, org.bukkit.block.Biome.PLAINS,
                        org.bukkit.block.Biome.SUNFLOWER_PLAINS, org.bukkit.block.Biome.MEADOW,
                        org.bukkit.block.Biome.SAVANNA, org.bukkit.block.Biome.FOREST);
                if (found == null) continue;
                Location site = found.getLocation();
                if (!w.getWorldBorder().isInside(site)) continue;
                int x = site.getBlockX();
                int z = site.getBlockZ();
                boolean fresh = true;
                for (int cx = (x - CLEAR - 16) >> 4; cx <= (x + CLEAR + 16) >> 4 && fresh; cx++) {
                    for (int cz = (z - CLEAR - 16) >> 4; cz <= (z + CLEAR + 16) >> 4; cz++) {
                        if (w.isChunkGenerated(cx, cz)) {
                            fresh = false;
                            break;
                        }
                    }
                }
                if (fresh) return site;
            }
        }
        return null;
    }

    private static Location buildAt(World w, int ox, int oz) {
        int y = Math.max(w.getSeaLevel(), w.getHighestBlockYAt(ox, oz));
        flatten(w, ox, y, oz);
        plaza(w, ox, y, oz);
        Material[][] features = {
                {Material.ANVIL, Material.FURNACE},             // Rin
                {Material.BOOKSHELF, Material.ENCHANTING_TABLE}, // Yuki
                {Material.CAULDRON, Material.FURNACE},          // Mika
                {Material.CHEST, Material.BOOKSHELF},           // Sora
                {Material.HAY_BLOCK, Material.IRON_BLOCK},      // Akari
                {Material.CHEST, Material.CAULDRON},            // Kaito
        };
        for (int i = 0; i < HOUSES; i++) {
            Vector d = dir(i);
            int hx = ox + (int) Math.round(d.getX() * RADIUS);
            int hz = oz + (int) Math.round(d.getZ() * RADIUS);
            cottage(w, hx, y, hz, facing(d.clone().multiply(-1)), features[i]);
        }
        return new Location(w, ox + 0.5, y + 1, oz + 0.5);
    }

    private static BlockFace facing(Vector v) {
        if (Math.abs(v.getX()) > Math.abs(v.getZ())) {
            return v.getX() > 0 ? BlockFace.EAST : BlockFace.WEST;
        }
        return v.getZ() > 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    private static void flatten(World w, int ox, int y, int oz) {
        for (int x = -CLEAR; x <= CLEAR; x++) {
            for (int z = -CLEAR; z <= CLEAR; z++) {
                double dist = Math.sqrt(x * x + z * z);
                if (dist > CLEAR) {
                    continue;
                }
                int edge = (int) Math.max(0, dist - (CLEAR - 6)); // soften the rim
                for (int dy = -4; dy <= 14; dy++) {
                    Block b = w.getBlockAt(ox + x, y + dy, oz + z);
                    if (dy < -edge) {
                        if (!b.getType().isSolid()) {
                            b.setType(Material.DIRT, false);
                        }
                    } else if (dy == -edge && dy <= 0) {
                        b.setType(Material.GRASS_BLOCK, false);
                    } else if (dy > 0 && dy > -edge) {
                        b.setType(Material.AIR, false);
                    }
                }
            }
        }
    }

    private static void plaza(World w, int ox, int y, int oz) {
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                if (x * x + z * z <= 52) {
                    w.getBlockAt(ox + x, y, oz + z).setType((x + z) % 3 == 0 ? Material.MOSSY_STONE_BRICKS : Material.STONE_BRICKS, false);
                }
            }
        }
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                boolean rim = Math.abs(x) == 2 || Math.abs(z) == 2;
                w.getBlockAt(ox + x, y + 1, oz + z).setType(rim ? Material.STONE_BRICK_SLAB : Material.WATER, false);
            }
        }
        w.getBlockAt(ox, y + 1, oz).setType(Material.CHISELED_STONE_BRICKS, false);
        w.getBlockAt(ox, y + 2, oz).setType(Material.GLOWSTONE, false);
        for (int[] c : new int[][]{{6, 6}, {-6, 6}, {6, -6}, {-6, -6}}) {
            blossom(w, ox + c[0], y + 1, oz + c[1]);
        }
        // Paths from the plaza to each cottage.
        for (int i = 0; i < HOUSES; i++) {
            Vector d = dir(i);
            for (double r = 7; r <= RADIUS - 4; r += 0.5) {
                w.getBlockAt(ox + (int) Math.round(d.getX() * r), y, oz + (int) Math.round(d.getZ() * r)).setType(Material.GRAVEL, false);
            }
        }
    }

    /** A blossom tree: oak trunk, pink canopy (pink wool reads well on 1.8). */
    private static void blossom(World w, int x, int y, int z) {
        for (int dy = 0; dy < 5; dy++) {
            w.getBlockAt(x, y + dy, z).setType(Material.OAK_LOG, false);
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 3; dy <= 6; dy++) {
                    int r = dy == 6 ? 1 : 2;
                    if (Math.abs(dx) <= r && Math.abs(dz) <= r && !(Math.abs(dx) == 2 && Math.abs(dz) == 2)) {
                        Block b = w.getBlockAt(x + dx, y + dy, z + dz);
                        if (b.isEmpty()) {
                            b.setType((dx + dz + dy) % 4 == 0 ? Material.WHITE_WOOL : Material.PINK_WOOL, false);
                        }
                    }
                }
            }
        }
    }

    /** A 7x7 cottage whose open doorway faces the plaza. */
    private static void cottage(World w, int cx, int y, int cz, BlockFace door, Material[] features) {
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean wall = Math.abs(x) == 3 || Math.abs(z) == 3;
                boolean corner = Math.abs(x) == 3 && Math.abs(z) == 3;
                w.getBlockAt(cx + x, y, cz + z).setType(Material.SPRUCE_PLANKS, false);
                for (int dy = 1; dy <= 3; dy++) {
                    Material m = !wall ? Material.AIR : corner ? Material.OAK_LOG
                            : dy == 2 && (x == 0 || z == 0) ? Material.GLASS_PANE : Material.OAK_PLANKS;
                    w.getBlockAt(cx + x, y + dy, cz + z).setType(m, false);
                }
                w.getBlockAt(cx + x, y + 4, cz + z).setType(wall ? Material.PINK_TERRACOTTA : Material.DARK_OAK_PLANKS, false);
            }
        }
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                w.getBlockAt(cx + x, y + 5, cz + z).setType(Math.abs(x) == 2 || Math.abs(z) == 2 ? Material.DARK_OAK_SLAB : Material.DARK_OAK_PLANKS, false);
            }
        }
        // Doorway (2 high) in the wall facing the plaza, with a torch above.
        int dx = door.getModX() * 3;
        int dz = door.getModZ() * 3;
        w.getBlockAt(cx + dx, y + 1, cz + dz).setType(Material.AIR, false);
        w.getBlockAt(cx + dx, y + 2, cz + dz).setType(Material.AIR, false);
        w.getBlockAt(cx, y + 3, cz).setType(Material.GLOWSTONE, false);
        // Furnishings against the back wall.
        int bx = -door.getModX() * 2;
        int bz = -door.getModZ() * 2;
        int sx = door.getModZ();
        int sz = door.getModX();
        w.getBlockAt(cx + bx + sx, y + 1, cz + bz + sz).setType(features[0], false);
        w.getBlockAt(cx + bx - sx, y + 1, cz + bz - sz).setType(features[1], false);
        w.getBlockAt(cx + bx, y + 1, cz + bz).setType(Material.CRAFTING_TABLE, false);
    }
}
