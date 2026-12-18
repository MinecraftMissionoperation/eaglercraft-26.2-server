package local.server.survivalplus.realms;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.quests.Quests;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.TreeType;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.loot.LootTables;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Creates the realm worlds, handles realm keys and travel, and adds themed ruins to new chunks. */
public final class Realms implements Listener {
    private final Map<Realm, World> worlds = new EnumMap<>(Realm.class);

    public Realms(SurvivalPlus plugin) {
        for (Realm r : Realm.values()) {
            Items.register("key_" + r.id(), Material.TRIPWIRE_HOOK, "&d" + r.display + " Key", 0, true,
                    "&7Right-click to travel to the", "&7" + r.display + ". Use it again there", "&7to return home.");
            World w = new WorldCreator(r.worldName()).environment(r.environment).generator(new RealmGenerator(r)).createWorld();
            if (w == null) {
                plugin.getLogger().severe("Could not create realm world " + r.worldName());
                continue;
            }
            w.getWorldBorder().setCenter(RealmGenerator.SPAWN, RealmGenerator.SPAWN);
            w.getWorldBorder().setSize(6000);
            worlds.put(r, w);
        }
        plugin.command("realm", (s, args) -> {
            if (!(s instanceof Player p)) {
                return;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("leave")) {
                if (Realm.of(p.getWorld()) == null) {
                    Text.send(p, "&cYou are not in a realm.");
                } else {
                    goHome(p);
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("tp") && p.hasPermission("survivalplus.admin")) {
                try {
                    enter(p, Realm.valueOf(args[1].toUpperCase()));
                } catch (IllegalArgumentException e) {
                    Text.send(p, "&cUnknown realm.");
                }
            } else {
                list(p);
            }
        });
        Bukkit.getScheduler().runTaskTimer(plugin, () -> worlds.forEach((r, w) -> {
            if (r.fixedTime != null) {
                w.setTime(r.fixedTime);
            }
        }), 100L, 100L);
    }

    private void list(Player p) {
        List<String> visited = Data.of(p).getStringList("realms");
        Menu menu = new Menu(1, "Realms");
        int i = 0;
        for (Realm r : Realm.values()) {
            boolean seen = visited.contains(r.id());
            menu.set(i++, Items.icon(seen ? Material.ENDER_EYE : Material.ENDER_PEARL, (seen ? "&a" : "&7") + r.display,
                    "&7Tier " + (r.ordinal() + 1), seen ? "&aVisited" : "&8Craft its key to enter",
                    "&8Key: tripwire hook + previous", "&8realm's essence (see /guide)"), null);
        }
        menu.open(p);
    }

    @EventHandler
    public void onKey(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        String id = Items.id(e.getItem());
        if (id == null || !id.startsWith("key_")) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        Realm target = Realm.valueOf(id.substring(4).toUpperCase());
        if (Realm.of(p.getWorld()) == target) {
            goHome(p);
        } else if (Realm.of(p.getWorld()) != null) {
            Text.send(p, "&cLeave this realm first (use its key or /realm leave).");
        } else {
            enter(p, target);
        }
    }

    void enter(Player p, Realm r) {
        World w = worlds.get(r);
        if (w == null) {
            Text.send(p, "&cThat realm is unavailable.");
            return;
        }
        if (Realm.of(p.getWorld()) == null) {
            Location from = p.getLocation();
            Data.of(p).set("realm_return", from.getWorld().getName() + "," + from.getX() + "," + from.getY() + "," + from.getZ());
        }
        p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation(), 80, 0.5, 1, 0.5);
        p.teleportAsync(w.getSpawnLocation()).thenRun(() -> {
            p.playSound(p.getLocation(), Sound.BLOCK_PORTAL_TRAVEL, 0.4f, 1.4f);
            p.showTitle(Title.title(Text.c("&d" + r.display), Text.c("&7Tier " + (r.ordinal() + 1) + " realm"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(700))));
        });
    }

    void goHome(Player p) {
        String raw = Data.of(p).getString("realm_return");
        Location to = null;
        if (raw != null) {
            String[] parts = raw.split(",");
            World w = Bukkit.getWorld(parts[0]);
            if (w != null) {
                to = new Location(w, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]));
            }
        }
        if (to == null) {
            to = Bukkit.getWorlds().get(0).getSpawnLocation();
        }
        p.teleportAsync(to);
    }

    @EventHandler
    public void onArrive(PlayerChangedWorldEvent e) {
        Realm r = Realm.of(e.getPlayer().getWorld());
        if (r == null) {
            return;
        }
        List<String> visited = new ArrayList<>(Data.of(e.getPlayer()).getStringList("realms"));
        if (!visited.contains(r.id())) {
            visited.add(r.id());
            Data.of(e.getPlayer()).set("realms", visited);
            if (visited.size() == Realm.values().length) {
                Quests.unlock(e.getPlayer(), "REALM_WALKER");
            }
        }
    }

    // ---- themed features, added on the main thread when a realm chunk is first generated ----

    @EventHandler
    public void onNewChunk(ChunkLoadEvent e) {
        Realm r = Realm.of(e.getWorld());
        if (r == null || !e.isNewChunk()) {
            return;
        }
        Chunk c = e.getChunk();
        if (Math.abs(c.getX()) <= 1 && Math.abs(c.getZ()) <= 1) {
            return; // keep the arrival area clear
        }
        Random rnd = new Random(e.getWorld().getSeed() ^ (c.getX() * 341873128712L + c.getZ() * 132897987541L));
        int x = c.getX() * 16 + 4 + rnd.nextInt(8);
        int z = c.getZ() * 16 + 4 + rnd.nextInt(8);
        World w = e.getWorld();
        int roll = rnd.nextInt(100);
        switch (r) {
            case ENCHANTED_FOREST -> {
                Block ground = surface(w, x, z);
                if (roll < 10) {
                    fairyRing(ground);
                } else if (roll < 14) {
                    w.generateTree(ground.getLocation().add(0, 1, 0), rnd, rnd.nextBoolean() ? TreeType.RED_MUSHROOM : TreeType.BROWN_MUSHROOM);
                } else if (roll < 16) {
                    shrine(ground, Material.MOSSY_STONE_BRICKS, Material.STONE_BRICKS, LootTables.SIMPLE_DUNGEON);
                }
            }
            case FROZEN_WILDS -> {
                Block ground = surface(w, x, z);
                if (roll < 18) {
                    spike(ground, Material.PACKED_ICE, 6 + rnd.nextInt(10));
                } else if (roll < 20) {
                    shrine(ground, Material.SPRUCE_PLANKS, Material.PACKED_ICE, LootTables.IGLOO_CHEST);
                }
            }
            case DESERT_RUINS -> {
                Block ground = surface(w, x, z);
                if (roll < 14) {
                    pillars(ground, rnd);
                } else if (roll < 18) {
                    shrine(ground, Material.CHISELED_SANDSTONE, Material.CUT_SANDSTONE, LootTables.DESERT_PYRAMID);
                }
            }
            case SKYLANDS -> {
                Block ground = surface(w, x, z);
                if (ground.getType() == Material.GRASS_BLOCK && roll < 35) {
                    w.generateTree(ground.getLocation().add(0, 1, 0), rnd, rnd.nextBoolean() ? TreeType.BIRCH : TreeType.TREE);
                } else if (ground.getType() == Material.GRASS_BLOCK && roll < 37) {
                    shrine(ground, Material.QUARTZ_BLOCK, Material.CHISELED_QUARTZ_BLOCK, LootTables.SIMPLE_DUNGEON);
                }
            }
            case VOLCANIC_WASTES -> {
                Block ground = surface(w, x, z);
                if (roll < 6) {
                    volcano(ground);
                } else if (roll < 16) {
                    spike(ground, Material.OBSIDIAN, 4 + rnd.nextInt(6));
                } else if (roll < 18) {
                    shrine(ground, Material.NETHER_BRICKS, Material.RED_NETHER_BRICKS, LootTables.NETHER_BRIDGE);
                }
            }
            case UNDERGROUND_KINGDOM -> {
                Block floor = caveFloor(w, x, z);
                if (floor != null && roll < 25) {
                    lamp(floor);
                } else if (floor != null && roll < 31) {
                    shrine(floor, Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS, LootTables.STRONGHOLD_CORRIDOR);
                }
            }
            case CORRUPTED_REALM -> {
                Block ground = surface(w, x, z);
                if (ground.getType().isSolid() && roll < 20) {
                    spike(ground, Material.PURPLE_STAINED_GLASS, 3 + rnd.nextInt(7));
                } else if (ground.getType().isSolid() && roll < 23) {
                    shrine(ground, Material.OBSIDIAN, Material.PURPLE_TERRACOTTA, LootTables.END_CITY_TREASURE);
                }
            }
        }
    }

    private static Block surface(World w, int x, int z) {
        return w.getHighestBlockAt(x, z);
    }

    private static Block caveFloor(World w, int x, int z) {
        for (int y = 100; y > 6; y--) {
            Block b = w.getBlockAt(x, y, z);
            if (b.getType().isSolid() && b.getRelative(0, 1, 0).isEmpty() && b.getRelative(0, 2, 0).isEmpty()) {
                return b;
            }
        }
        return null;
    }

    private static void fairyRing(Block center) {
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * 2 * i / 10;
            Block b = center.getWorld().getHighestBlockAt(center.getX() + (int) Math.round(Math.cos(a) * 3), center.getZ() + (int) Math.round(Math.sin(a) * 3));
            if (b.getType() == Material.GRASS_BLOCK) {
                b.getRelative(0, 1, 0).setType(i % 2 == 0 ? Material.RED_MUSHROOM : Material.BROWN_MUSHROOM);
            }
        }
        center.setType(Material.GLOWSTONE);
    }

    private static void spike(Block base, Material mat, int height) {
        for (int y = 1; y <= height; y++) {
            int r = y < height / 3 ? 1 : 0;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    base.getRelative(dx, y, dz).setType(mat, false);
                }
            }
        }
    }

    private static void pillars(Block ground, Random rnd) {
        for (int i = 0; i < 4; i++) {
            Block b = ground.getRelative(i % 2 * 4 - 2, 0, i / 2 * 4 - 2);
            Block top = b.getWorld().getHighestBlockAt(b.getX(), b.getZ());
            int h = 2 + rnd.nextInt(4);
            for (int y = 1; y <= h; y++) {
                top.getRelative(0, y, 0).setType(y == h ? Material.CHISELED_SANDSTONE : Material.CUT_SANDSTONE, false);
            }
        }
    }

    private static void volcano(Block ground) {
        int height = 9;
        for (int y = 0; y <= height; y++) {
            int r = (height - y) * 3 / height + 1; // max 4: stays inside the new chunk
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz <= r * r) {
                        boolean core = dx * dx + dz * dz <= 1;
                        ground.getRelative(dx, y, dz).setType(core && y > 1 ? Material.LAVA : y % 3 == 0 ? Material.OBSIDIAN : Material.NETHERRACK, false);
                    }
                }
            }
        }
    }

    private static void lamp(Block floor) {
        for (int y = 1; y <= 4; y++) {
            floor.getRelative(0, y, 0).setType(Material.STONE_BRICK_WALL, false);
        }
        floor.getRelative(0, 5, 0).setType(Material.GLOWSTONE, false);
    }

    /** A small walled shrine with a loot chest, used by every realm in its own materials. */
    private static void shrine(Block ground, Material floor, Material wall, LootTables loot) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                ground.getRelative(dx, 0, dz).setType(floor, false);
                for (int y = 1; y <= 3; y++) {
                    boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                    ground.getRelative(dx, y, dz).setType(corner ? wall : Material.AIR, false);
                }
                ground.getRelative(dx, 4, dz).setType(wall, false);
            }
        }
        Block chest = ground.getRelative(0, 1, 0);
        chest.setType(Material.CHEST, false);
        if (chest.getState() instanceof Chest state) {
            state.setLootTable(loot.getLootTable());
            state.update(true, false);
        }
    }
}
