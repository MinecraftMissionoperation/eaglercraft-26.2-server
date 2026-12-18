package local.server.survivalplus.realms;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.util.noise.SimplexOctaveGenerator;

import java.util.List;
import java.util.Random;

/**
 * Terrain for one realm. Only the block shape is custom: vanilla decorations (trees, ores,
 * flowers) and, for surface realms, structures still run on top of it, using the realm's biome.
 */
public final class RealmGenerator extends ChunkGenerator {
    static final int SPAWN = 8;
    private final Realm realm;
    private volatile Noise noise;

    private record Noise(long seed, SimplexOctaveGenerator height, SimplexOctaveGenerator detail, SimplexOctaveGenerator volume) {
    }

    public RealmGenerator(Realm realm) {
        this.realm = realm;
    }

    private Noise noise(long seed) {
        Noise n = noise;
        if (n == null || n.seed != seed) {
            SimplexOctaveGenerator h = new SimplexOctaveGenerator(seed, 6);
            h.setScale(1 / 160.0);
            SimplexOctaveGenerator d = new SimplexOctaveGenerator(seed + 1, 4);
            d.setScale(1 / 36.0);
            SimplexOctaveGenerator v = new SimplexOctaveGenerator(seed + 2, 3);
            v.setScale(1 / 42.0);
            n = new Noise(seed, h, d, v);
            noise = n;
        }
        return n;
    }

    /** Surface height for HILLS/DUNES realms; also used for the spawn point. */
    int heightAt(Noise n, int x, int z) {
        double h = n.height.noise(x, z, 0.5, 0.5, true);
        double d = n.detail.noise(x, z, 0.5, 0.5, true);
        if (realm.shape == Realm.Shape.DUNES) {
            return (int) (realm.baseHeight + (1 - Math.abs(h)) * realm.amplitude + d * 3);
        }
        return (int) (realm.baseHeight + h * realm.amplitude + d * realm.amplitude * 0.2);
    }

    boolean solidIsland(Noise n, int x, int y, int z) {
        double mask = n.height.noise(x, z, 0.5, 0.5, true);
        double v = n.volume.noise(x, y, z, 0.5, 0.5, true);
        double dy = (y - realm.baseHeight) / (double) realm.amplitude;
        return v + 0.7 * mask - dy * dy * 1.4 > 0.3;
    }

    boolean openCavern(Noise n, int x, int y, int z) {
        double v = n.volume.noise(x, y * 1.6, z, 0.5, 0.5, true);
        double dx = x - SPAWN;
        double dz = z - SPAWN;
        boolean hall = dx * dx + dz * dz < 144 && y >= realm.baseHeight - 2 && y <= realm.baseHeight + 10;
        return hall || v > 0.22;
    }

    @Override
    public void generateNoise(WorldInfo info, Random random, int cx, int cz, ChunkData data) {
        Noise n = noise(info.getSeed());
        int min = data.getMinHeight();
        int max = Math.min(data.getMaxHeight(), realm.environment == World.Environment.NETHER ? 128 : 320);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int wx = cx * 16 + x;
                int wz = cz * 16 + z;
                switch (realm.shape) {
                    case HILLS, DUNES -> column(data, x, z, min, heightAt(n, wx, wz));
                    case ISLANDS -> islands(n, data, x, z, wx, wz);
                    case CAVERN -> cavern(n, data, x, z, wx, wz, min, max);
                }
            }
        }
        if (cx == 0 && cz == 0) {
            platform(data, spawnY(n));
        }
    }

    private void column(ChunkData data, int x, int z, int min, int h) {
        data.setBlock(x, min, z, Material.BEDROCK);
        for (int y = min + 1; y <= h; y++) {
            data.setBlock(x, y, z, y > h - 1 ? realm.top : y > h - 4 ? realm.filler : realm.stone);
        }
        if (realm.fluid != null) {
            for (int y = h + 1; y <= realm.seaLevel; y++) {
                data.setBlock(x, y, z, realm.fluid);
            }
        }
    }

    private void islands(Noise n, ChunkData data, int x, int z, int wx, int wz) {
        int depth = 0;
        int lo = Math.max(data.getMinHeight(), realm.baseHeight - realm.amplitude);
        int hi = Math.min(data.getMaxHeight() - 1, realm.baseHeight + realm.amplitude);
        for (int y = hi; y >= lo; y--) {
            if (solidIsland(n, wx, y, wz)) {
                data.setBlock(x, y, z, depth == 0 ? realm.top : depth < 3 ? realm.filler : realm.stone);
                depth++;
            } else {
                depth = 0;
            }
        }
    }

    private void cavern(Noise n, ChunkData data, int x, int z, int wx, int wz, int min, int max) {
        int roof = Math.min(max - 1, 120);
        data.setBlock(x, min, z, Material.BEDROCK);
        data.setBlock(x, roof, z, Material.BEDROCK);
        for (int y = min + 1; y < roof; y++) {
            if (y < 4 || y > roof - 8 || !openCavern(n, wx, y, wz)) {
                data.setBlock(x, y, z, y < 0 ? Material.DEEPSLATE : Material.STONE);
            }
        }
    }

    int spawnY(Noise n) {
        return switch (realm.shape) {
            case HILLS, DUNES -> Math.max(heightAt(n, SPAWN, SPAWN), realm.seaLevel);
            case ISLANDS, CAVERN -> realm.baseHeight;
        };
    }

    /** A 7x7 platform with headroom at the spawn point, so arrival is always safe. */
    private void platform(ChunkData data, int y) {
        for (int x = SPAWN - 3; x <= SPAWN + 3; x++) {
            for (int z = SPAWN - 3; z <= SPAWN + 3; z++) {
                data.setBlock(x, y, z, Material.CHISELED_STONE_BRICKS);
                for (int up = 1; up <= 4; up++) {
                    data.setBlock(x, y + up, z, Material.AIR);
                }
            }
        }
        data.setBlock(SPAWN, y, SPAWN, Material.GLOWSTONE);
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        return new Location(world, SPAWN + 0.5, spawnY(noise(world.getSeed())) + 1, SPAWN + 0.5);
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo info) {
        return new BiomeProvider() {
            @Override
            public Biome getBiome(WorldInfo w, int x, int y, int z) {
                return realm.biome;
            }

            @Override
            public List<Biome> getBiomes(WorldInfo w) {
                return List.of(realm.biome);
            }
        };
    }

    @Override
    public boolean shouldGenerateDecorations() {
        return true;
    }

    @Override
    public boolean shouldGenerateMobs() {
        return true;
    }

    @Override
    public boolean shouldGenerateStructures() {
        return realm.structures;
    }
}
