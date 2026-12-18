package local.server.survivalplus.world;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.econ.Economy;
import local.server.survivalplus.gear.Enchants;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Random overworld events every 25-45 minutes: meteor showers, blood moons and treasure goblins. */
public final class WorldEvents implements Listener {
    private static final org.bukkit.NamespacedKey METEOR = Items.key("meteor_block");
    private static final org.bukkit.NamespacedKey GOBLIN = Items.key("goblin");
    private boolean bloodMoon;
    private int minutesUntilNext = 25;

    public WorldEvents(SurvivalPlus plugin) {
        plugin.command("spevent", (s, args) -> {
            if (args.length == 1 && start(args[0])) {
                Text.send(s, "&aStarted " + args[0] + ".");
            } else {
                Text.send(s, "&cUsage: /spevent <meteor|bloodmoon|goblin> (needs a player in the overworld)");
            }
        });
        Bukkit.getScheduler().runTaskTimer(plugin, this::minute, 1200L, 1200L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::checkBloodMoon, 200L, 200L);
    }

    private static World overworld() {
        return Bukkit.getWorlds().get(0);
    }

    private void minute() {
        if (overworld().getPlayers().isEmpty() || --minutesUntilNext > 0) {
            return;
        }
        minutesUntilNext = ThreadLocalRandom.current().nextInt(25, 46);
        String[] events = {"meteor", "goblin", "bloodmoon"};
        start(events[ThreadLocalRandom.current().nextInt(events.length)]);
    }

    boolean start(String name) {
        List<Player> players = new ArrayList<>(overworld().getPlayers());
        if (players.isEmpty()) {
            return false;
        }
        Player target = players.get(ThreadLocalRandom.current().nextInt(players.size()));
        switch (name) {
            case "meteor" -> meteorShower(target);
            case "goblin" -> goblin(target);
            case "bloodmoon" -> {
                if (overworld().getTime() < 13000 || overworld().getTime() > 23000) {
                    overworld().setTime(13000);
                }
                setBloodMoon(true);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // ---- meteor shower ----

    private void meteorShower(Player near) {
        World w = near.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location center = near.getLocation().add(r.nextInt(-60, 61), 0, r.nextInt(-60, 61));
        Bukkit.broadcast(Text.c("&6☄ A meteor shower is falling near &e" + center.getBlockX() + ", " + center.getBlockZ() + "&6!"));
        for (int i = 0; i < 5; i++) {
            int delay = i * 30;
            Bukkit.getScheduler().runTaskLater(SurvivalPlus.get(), () -> {
                Location at = center.clone().add(r.nextInt(-15, 16), 0, r.nextInt(-15, 16));
                at.setY(Math.min(w.getMaxHeight() - 2, w.getHighestBlockYAt(at) + 60));
                FallingBlock fb = w.spawn(at, FallingBlock.class, f -> {
                    f.setBlockData(Material.OBSIDIAN.createBlockData());
                    f.setDropItem(false);
                    f.setVelocity(new Vector(r.nextDouble(-0.3, 0.3), -1.5, r.nextDouble(-0.3, 0.3)));
                    f.getPersistentDataContainer().set(METEOR, PersistentDataType.BYTE, (byte) 1);
                });
                w.playSound(at, Sound.ENTITY_WITHER_SHOOT, 2f, 0.5f);
                fb.setFireTicks(200);
            }, delay);
        }
    }

    @EventHandler
    public void onLand(EntityChangeBlockEvent e) {
        if (!(e.getEntity() instanceof FallingBlock fb) || !fb.getPersistentDataContainer().has(METEOR)) {
            return;
        }
        e.setCancelled(true);
        Block impact = e.getBlock();
        World w = impact.getWorld();
        w.createExplosion(impact.getLocation(), 2.5f, false, false);
        w.spawnParticle(Particle.LAVA, impact.getLocation(), 30, 1.5, 1, 1.5);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Material[] ores = {Material.IRON_ORE, Material.GOLD_ORE, Material.IRON_ORE, Material.DIAMOND_ORE, Material.EMERALD_ORE};
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Block b = impact.getRelative(dx, 0, dz);
                if (b.isEmpty() || b.isLiquid() || b.isPassable()) {
                    b.setType(r.nextInt(3) == 0 ? ores[r.nextInt(ores.length)] : Material.OBSIDIAN);
                }
            }
        }
        impact.getRelative(0, 1, 0).setType(Material.GLOWSTONE);
    }

    // ---- treasure goblin ----

    private void goblin(Player near) {
        Location at = near.getLocation().add(near.getLocation().getDirection().setY(0).normalize().multiply(8));
        at.setY(at.getWorld().getHighestBlockYAt(at) + 1);
        Zombie g = at.getWorld().spawn(at, Zombie.class, CreatureSpawnEvent.SpawnReason.CUSTOM, z -> {
            z.setBaby();
            z.customName(Text.c("&6&lTreasure Goblin"));
            z.setCustomNameVisible(true);
            z.setPersistent(false);
            z.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(0.38);
            z.getAttribute(Attribute.MAX_HEALTH).setBaseValue(40);
            z.setHealth(40);
            z.getEquipment().setItemInMainHand(new org.bukkit.inventory.ItemStack(Material.GOLD_INGOT));
            z.getEquipment().setItemInMainHandDropChance(0f);
            z.getPersistentDataContainer().set(GOBLIN, PersistentDataType.BYTE, (byte) 1);
        });
        near.showTitle(Title.title(Text.c("&6Treasure Goblin!"), Text.c("&eCatch it before it escapes!"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(400))));
        Bukkit.getScheduler().runTaskTimer(SurvivalPlus.get(), task -> {
            if (!g.isValid()) {
                task.cancel();
                return;
            }
            // Flee from the nearest player.
            Player p = g.getWorld().getPlayers().stream().min((a, b) -> Double.compare(a.getLocation().distanceSquared(g.getLocation()),
                    b.getLocation().distanceSquared(g.getLocation()))).orElse(null);
            if (p != null) {
                Vector away = g.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0).normalize().multiply(10);
                g.getPathfinder().moveTo(g.getLocation().add(away), 1.6);
            }
        }, 10L, 20L);
        Bukkit.getScheduler().runTaskLater(SurvivalPlus.get(), () -> {
            if (g.isValid()) {
                g.getWorld().spawnParticle(Particle.LARGE_SMOKE, g.getLocation(), 20, 0.3, 0.5, 0.3);
                g.remove();
            }
        }, 20L * 60);
    }

    @EventHandler
    public void onGoblinTarget(EntityTargetEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(GOBLIN)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onGoblinDeath(EntityDeathEvent e) {
        if (!e.getEntity().getPersistentDataContainer().has(GOBLIN)) {
            return;
        }
        Player killer = e.getEntity().getKiller();
        e.getDrops().clear();
        e.getDrops().add(Items.make("treasure_crate"));
        e.getDrops().add(Enchants.randomRune());
        if (killer != null) {
            Economy.give(killer, 150);
            Text.send(killer, "&6You caught the Treasure Goblin! &e+150 coins");
        }
    }

    // ---- blood moon ----

    private void setBloodMoon(boolean on) {
        if (bloodMoon == on) {
            return;
        }
        bloodMoon = on;
        Economy.coinMultiplier = on ? 2.0 : 1.0;
        Mobs.damageMultiplier = on ? 1.25 : 1.0;
        for (Player p : overworld().getPlayers()) {
            p.showTitle(Title.title(Text.c(on ? "&4Blood Moon" : "&eDawn"), Text.c(on ? "&cMonsters are stronger. Coins are doubled." : "&7The blood moon fades."),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(800))));
            p.playSound(p.getLocation(), on ? Sound.ENTITY_WITHER_SPAWN : Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 0.6f);
        }
    }

    private void checkBloodMoon() {
        long t = overworld().getTime();
        if (bloodMoon && (t < 13000 || t > 23000)) {
            setBloodMoon(false);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBloodSpawn(CreatureSpawnEvent e) {
        if (bloodMoon && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL && e.getEntity().getWorld() == overworld()
                && e.getEntity() instanceof org.bukkit.entity.Enemy && ThreadLocalRandom.current().nextBoolean()) {
            Bukkit.getScheduler().runTask(SurvivalPlus.get(), () ->
                    e.getLocation().getWorld().spawnEntity(e.getLocation(), e.getEntityType(), CreatureSpawnEvent.SpawnReason.CUSTOM));
        }
    }
}
