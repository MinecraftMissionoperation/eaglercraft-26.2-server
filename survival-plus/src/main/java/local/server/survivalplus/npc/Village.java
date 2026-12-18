package local.server.survivalplus.npc;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Uses only blocks that exist in 1.8, so browser clients see them unchanged. Builds Sakura Village once: a plaza with a fountain and blossom trees, ringed by six cottages. */
final class Village {
    static final int HOUSES = 6;
    static final int RADIUS = 18;
    private static final int CLEAR = 30;
    private static final int SEARCH_RADIUS = 24;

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

    /** Finds a dry, reasonably level site before changing any blocks. */
    static CompletableFuture<Location> build(World w, Plugin plugin) {
        List<Location> sites = findUnexploredSites(w, w.getSpawnLocation());
        if (sites.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "No unexplored village site found. Explore farther or configure a suitable site before rebuilding."));
        }
        return trySite(w, plugin, sites, 0);
    }

    private static CompletableFuture<Location> trySite(World w, Plugin plugin, List<Location> sites, int index) {
        if (index == sites.size()) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "No flat, dry, structure-free village site found in the searched area."));
        }
        Location site = sites.get(index);
        int ox = site.getBlockX();
        int oz = site.getBlockZ();
        if (!isFresh(w, ox, oz)) return trySite(w, plugin, sites, index + 1);
        List<CompletableFuture<Chunk>> chunks = new ArrayList<>();
        int extent = CLEAR + SEARCH_RADIUS;
        for (int cx = (ox - extent) >> 4; cx <= (ox + extent) >> 4; cx++) {
            for (int cz = (oz - extent) >> 4; cz <= (oz + extent) >> 4; cz++) {
                chunks.add(w.getChunkAtAsync(cx, cz));
            }
        }
        return CompletableFuture.allOf(chunks.toArray(CompletableFuture[]::new)).thenCompose(unused -> {
            CompletableFuture<Location> done = new CompletableFuture<>();
            Bukkit.getScheduler().runTask(plugin, () -> {
                List<Chunk> tickets = new ArrayList<>();
                try {
                    for (var future : chunks) {
                        Chunk chunk = future.join();
                        if (chunk.addPluginChunkTicket(plugin)) tickets.add(chunk);
                    }
                    Location built = null;
                    for (int attempt = -1; attempt < 8; attempt++) {
                        double angle = attempt * Math.PI / 4;
                        int x = ox + (attempt < 0 ? 0 : (int) Math.round(Math.cos(angle) * SEARCH_RADIUS));
                        int z = oz + (attempt < 0 ? 0 : (int) Math.round(Math.sin(angle) * SEARCH_RADIUS));
                        Surface surface = inspectSurface(w, x, z, plugin);
                        if (surface == null || overlapsStructure(chunks, x, z, surface.level())) continue;
                        built = buildAt(w, x, z, surface);
                        break;
                    }
                    done.complete(built);
                } catch (RuntimeException failure) {
                    done.completeExceptionally(failure);
                } finally {
                    for (Chunk chunk : tickets) chunk.removePluginChunkTicket(plugin);
                }
            });
            return done;
        }).thenCompose(built -> built != null ? CompletableFuture.completedFuture(built)
                : trySite(w, plugin, sites, index + 1));
    }

    private static boolean isFresh(World w, int x, int z) {
        int extent = CLEAR + SEARCH_RADIUS + 16;
        for (int cx = (x - extent) >> 4; cx <= (x + extent) >> 4; cx++) {
            for (int cz = (z - extent) >> 4; cz <= (z + extent) >> 4; cz++) {
                if (w.isChunkGenerated(cx, cz)) return false;
            }
        }
        return true;
    }

    private static List<Location> findUnexploredSites(World w, Location spawn) {
        List<Location> sites = new ArrayList<>();
        for (int distance : new int[]{128, 256, 512, 768, 1024, 1536, 2048, 3072, 4096, 6144, 8192, 12288, 16384}) {
            for (int direction = 0; direction < 16; direction++) {
                double angle = direction * Math.PI / 8;
                Location probe = spawn.clone().add(Math.round(Math.cos(angle) * distance), 0,
                        Math.round(Math.sin(angle) * distance));
                var found = w.locateNearestBiome(probe, 128, org.bukkit.block.Biome.PLAINS,
                        org.bukkit.block.Biome.SUNFLOWER_PLAINS, org.bukkit.block.Biome.MEADOW,
                        org.bukkit.block.Biome.SAVANNA, org.bukkit.block.Biome.FOREST);
                if (found == null) continue;
                Location site = found.getLocation();
                int x = site.getBlockX(), z = site.getBlockZ();
                if (!w.getWorldBorder().isInside(new Location(w, x - CLEAR - SEARCH_RADIUS, 0, z - CLEAR - SEARCH_RADIUS))
                        || !w.getWorldBorder().isInside(new Location(w, x + CLEAR + SEARCH_RADIUS, 0, z + CLEAR + SEARCH_RADIUS))
                        || !isFresh(w, x, z)) continue;
                if (sites.stream().anyMatch(s -> Math.abs(s.getBlockX() - x) <= CLEAR * 3
                        && Math.abs(s.getBlockZ() - z) <= CLEAR * 3)) continue;
                sites.add(site);
                if (sites.size() == 32) return sites;
            }
        }
        return sites;
    }

    private record Surface(int level, int[][] ground, int[][] top) {}

    private static boolean overlapsStructure(List<CompletableFuture<Chunk>> chunks, int x, int z, int level) {
        for (var chunk : chunks) {
            for (var structure : chunk.join().getStructures()) {
                if (structure.getPieces().isEmpty() && intersectsSite(structure.getBoundingBox(), x, z, level)) return true;
                for (var piece : structure.getPieces()) {
                    if (intersectsSite(piece.getBoundingBox(), x, z, level)) return true;
                }
            }
        }
        return false;
    }

    private static boolean intersectsSite(BoundingBox box, int x, int z, int level) {
        if (box.getMaxY() < level - 16) return false;
        double dx = Math.max(0, Math.max(box.getMinX() - x, x - box.getMaxX()));
        double dz = Math.max(0, Math.max(box.getMinZ() - z, z - box.getMaxZ()));
        return dx * dx + dz * dz <= CLEAR * CLEAR;
    }

    private static boolean naturalGround(Material material) {
        if (material.name().endsWith("_TERRACOTTA")) return true;
        return switch (material) {
            case GRASS_BLOCK, DIRT, DIRT_PATH, COARSE_DIRT, ROOTED_DIRT, PODZOL, MYCELIUM, MOSS_BLOCK,
                 SAND, RED_SAND, SANDSTONE, RED_SANDSTONE, STONE, ANDESITE, DIORITE, GRANITE,
                 SNOW_BLOCK, GRAVEL, CLAY, MUD, PACKED_MUD, MUDDY_MANGROVE_ROOTS, CALCITE, TUFF, DRIPSTONE_BLOCK, DEEPSLATE,
                 TERRACOTTA -> true;
            default -> false;
        };
    }

    private static Surface inspectSurface(World w, int ox, int oz, Plugin plugin) {
        int size = CLEAR * 2 + 1;
        int[][] ground = new int[size][size], top = new int[size][size];
        for (int[] row : ground) Arrays.fill(row, Integer.MIN_VALUE);
        int[] core = new int[size * size];
        int[] wetHeights = new int[size * size];
        int count = 0;
        int wetCore = 0;
        for (int x = -CLEAR; x <= CLEAR; x++) {
            for (int z = -CLEAR; z <= CLEAR; z++) {
                double distance = Math.hypot(x, z);
                if (distance > CLEAR) continue;
                int highest = w.getHighestBlockYAt(ox + x, oz + z, HeightMap.WORLD_SURFACE);
                int y = highest;
                int water = 0;
                while (y > Math.max(w.getMinHeight() + 5, highest - 48)) {
                    Material type = w.getBlockAt(ox + x, y, oz + z).getType();
                    if (naturalGround(type)) break;
                    if (type == Material.WATER || type == Material.BUBBLE_COLUMN) water++;
                    else if (type == Material.LAVA || type == Material.BEDROCK || type == Material.BARRIER) break;
                    y--;
                }
                Material groundType = w.getBlockAt(ox + x, y, oz + z).getType();
                boolean valid = naturalGround(groundType) && y >= w.getMinHeight() + 5
                        && y <= w.getMaxHeight() - 12 && highest - y <= 48 && water <= 16;
                if (!valid) {
                    if (distance <= VillageTerrain.CORE_RADIUS) {
                        plugin.getLogger().info("Skipping village site " + ox + ", " + oz + " at " + (ox + x) + ", " + (oz + z)
                                + " with surface " + groundType + " at " + y + " (top " + highest + ").");
                        return null;
                    }
                    continue;
                }
                ground[x + CLEAR][z + CLEAR] = y;
                top[x + CLEAR][z + CLEAR] = highest;
                if (distance <= VillageTerrain.CORE_RADIUS) {
                    if (water > 0) wetHeights[wetCore++] = y;
                    else core[count++] = y;
                }
            }
        }
        if (wetCore > (count + wetCore) / 5) {
            plugin.getLogger().info("Skipping wet village site " + ox + ", " + oz + ".");
            return null;
        }
        Integer level = VillageTerrain.level(Arrays.copyOf(core, count));
        if (level == null) {
            plugin.getLogger().info("Skipping steep village site " + ox + ", " + oz + ".");
            return null;
        }
        for (int i = 0; i < wetCore; i++) {
            if (level - wetHeights[i] > 20) return null;
        }
        return new Surface(level, ground, top);
    }

    private static Location buildAt(World w, int ox, int oz, Surface surface) {
        int y = surface.level();
        flatten(w, ox, oz, surface);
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

    private static void flatten(World w, int ox, int oz, Surface surface) {
        for (int x = -CLEAR; x <= CLEAR; x++) {
            for (int z = -CLEAR; z <= CLEAR; z++) {
                double dist = Math.sqrt(x * x + z * z);
                int original = surface.ground()[x + CLEAR][z + CLEAR];
                if (dist > CLEAR || original == Integer.MIN_VALUE) continue;
                // Leave steep terrain outside the building area untouched.
                if (dist > VillageTerrain.CORE_RADIUS && Math.abs(original - surface.level()) > 12) continue;
                int y = VillageTerrain.gradedHeight(original, surface.level(), dist);
                int bx = ox + x, bz = oz + z;
                for (int by = original + 1; by < y; by++) {
                    w.getBlockAt(bx, by, bz).setType(Material.DIRT, false);
                }
                for (int by = y + 1; by <= surface.top()[x + CLEAR][z + CLEAR]; by++) {
                    w.getBlockAt(bx, by, bz).setType(Material.AIR, false);
                }
                w.getBlockAt(bx, y, bz).setType(Material.GRASS_BLOCK, false);
                for (int by = y - 1; by >= y - 4; by--) {
                    Block below = w.getBlockAt(bx, by, bz);
                    if (!below.getType().isSolid()) below.setType(Material.DIRT, false);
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
