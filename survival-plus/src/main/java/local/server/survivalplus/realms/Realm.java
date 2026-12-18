package local.server.survivalplus.realms;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;

/**
 * The seven themed realms. Each is a separate Bukkit world with its own generator. Environment
 * picks how the 1.8 client draws the sky (overworld sky, nether fog, or end sky).
 */
public enum Realm {
    ENCHANTED_FOREST("Enchanted Forest", World.Environment.NORMAL, Biome.FLOWER_FOREST, Shape.HILLS,
            Material.GRASS_BLOCK, Material.DIRT, Material.STONE, Material.WATER, 62, 72, 18, true, null),
    FROZEN_WILDS("Frozen Wilds", World.Environment.NORMAL, Biome.SNOWY_TAIGA, Shape.HILLS,
            Material.SNOW_BLOCK, Material.PACKED_ICE, Material.STONE, Material.ICE, 62, 76, 34, true, null),
    DESERT_RUINS("Desert Ruins", World.Environment.NORMAL, Biome.DESERT, Shape.DUNES,
            Material.SAND, Material.SANDSTONE, Material.SANDSTONE, Material.WATER, 50, 66, 14, true, 6000L),
    SKYLANDS("Skylands", World.Environment.NORMAL, Biome.PLAINS, Shape.ISLANDS,
            Material.GRASS_BLOCK, Material.DIRT, Material.STONE, null, 0, 100, 40, false, null),
    VOLCANIC_WASTES("Volcanic Wastes", World.Environment.NETHER, Biome.NETHER_WASTES, Shape.HILLS,
            Material.NETHERRACK, Material.COAL_BLOCK, Material.OBSIDIAN, Material.LAVA, 34, 46, 22, false, null),
    UNDERGROUND_KINGDOM("Underground Kingdom", World.Environment.NORMAL, Biome.PLAINS, Shape.CAVERN,
            Material.STONE, Material.STONE, Material.STONE, Material.WATER, 0, 40, 0, false, 18000L),
    CORRUPTED_REALM("Corrupted Realm", World.Environment.THE_END, Biome.SMALL_END_ISLANDS, Shape.ISLANDS,
            Material.PURPLE_TERRACOTTA, Material.END_STONE, Material.OBSIDIAN, null, 0, 90, 35, false, null);

    public enum Shape { HILLS, DUNES, ISLANDS, CAVERN }

    public final String display;
    public final World.Environment environment;
    public final Biome biome;
    public final Shape shape;
    public final Material top;
    public final Material filler;
    public final Material stone;
    public final Material fluid;
    public final int seaLevel;
    public final int baseHeight;
    public final int amplitude;
    public final boolean structures;
    public final Long fixedTime;

    Realm(String display, World.Environment environment, Biome biome, Shape shape, Material top, Material filler,
          Material stone, Material fluid, int seaLevel, int baseHeight, int amplitude, boolean structures, Long fixedTime) {
        this.display = display;
        this.environment = environment;
        this.biome = biome;
        this.shape = shape;
        this.top = top;
        this.filler = filler;
        this.stone = stone;
        this.fluid = fluid;
        this.seaLevel = seaLevel;
        this.baseHeight = baseHeight;
        this.amplitude = amplitude;
        this.structures = structures;
        this.fixedTime = fixedTime;
    }

    public String id() {
        return name().toLowerCase();
    }

    public String worldName() {
        return "realm_" + id();
    }

    public static Realm of(World w) {
        if (w == null || !w.getName().startsWith("realm_")) {
            return null;
        }
        try {
            return valueOf(w.getName().substring(6).toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
