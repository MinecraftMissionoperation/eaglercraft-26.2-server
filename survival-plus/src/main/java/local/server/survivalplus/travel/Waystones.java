package local.server.survivalplus.travel;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.quests.Quests;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Placeable lodestone waystones. Right-click to attune; teleport between attuned stones for 1 level. */
public final class Waystones implements Listener {
    private final File file;
    private final YamlConfiguration store;

    public Waystones(SurvivalPlus plugin) {
        file = new File(plugin.getDataFolder(), "waystones.yml");
        store = YamlConfiguration.loadConfiguration(file);
        Items.register("waystone", Material.LODESTONE, "&bWaystone", 0, true,
                "&7Place it, then right-click to attune.", "&7Rename it in an anvil to name the stone.",
                "&7Travel between attuned waystones (1 level).");
    }

    private static String key(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private static Location location(String key) {
        String[] p = key.split(",");
        if (p.length != 4) return null;
        World w = Bukkit.getWorld(p[0]);
        if (w == null) return null;
        try {
            return new Location(w, Integer.parseInt(p[1]) + 0.5, Integer.parseInt(p[2]) + 1, Integer.parseInt(p[3]) + 0.5);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public record Destination(String name, Location location) { }

    /** Finds a previously attuned stone in the current world without loading chunks. */
    public Destination nearestAttuned(Player p) {
        Destination nearest = null;
        double distance = Double.MAX_VALUE;
        for (String key : Data.of(p).getStringList("waystones")) {
            if (!store.contains(key)) continue;
            Location at = location(key);
            if (at == null || at.getWorld() != p.getWorld()) continue;
            double d = at.distanceSquared(p.getLocation());
            if (d > 4 && d < distance) {
                distance = d;
                nearest = new Destination(store.getString(key, "Waystone"), at);
            }
        }
        return nearest;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!Items.is(e.getItemInHand(), "waystone")) {
            return;
        }
        Component custom = e.getItemInHand().getItemMeta().customName();
        String name = custom != null ? Text.plain(custom) : Text.plain(e.getItemInHand().getItemMeta().displayName());
        if (name.equals("Waystone")) {
            name = "Waystone " + e.getBlock().getX() + ", " + e.getBlock().getZ();
        }
        store.set(key(e.getBlock()), name.length() > 30 ? name.substring(0, 30) : name);
        save();
        attune(e.getPlayer(), key(e.getBlock()));
        Text.send(e.getPlayer(), "&bWaystone &f" + name + "&b placed and attuned.");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK
                || e.getClickedBlock().getType() != Material.LODESTONE || !store.contains(key(e.getClickedBlock()))) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        String here = key(e.getClickedBlock());
        if (attune(p, here)) {
            Text.send(p, "&bAttuned to &f" + store.getString(here) + "&b.");
        }
        open(p, here);
    }

    private boolean attune(Player p, String key) {
        List<String> known = new ArrayList<>(Data.of(p).getStringList("waystones"));
        if (known.contains(key)) {
            return false;
        }
        known.add(key);
        Data.of(p).set("waystones", known);
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.5f);
        if (known.size() >= 5) {
            Quests.unlock(p, "WAYFARER");
        }
        return true;
    }

    private void open(Player p, String here) {
        open(p, here, 0);
    }

    private void open(Player p, String here, int page) {
        List<String> known = new ArrayList<>(Data.of(p).getStringList("waystones"));
        known.removeIf(k -> !store.contains(k));
        Data.of(p).set("waystones", known);
        int pages = Math.max(1, (known.size() + 44) / 45);
        int selected = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(6, "Waystones (" + (selected + 1) + "/" + pages + ")");
        int start = selected * 45;
        for (int i = 0; i < 45 && start + i < known.size(); i++) {
            String k = known.get(start + i);
            boolean current = k.equals(here);
            Location loc = location(k);
            String where = loc == null ? "&cworld not loaded" : "&7" + loc.getWorld().getName() + " " + loc.getBlockX() + ", " + loc.getBlockZ();
            menu.set(i, Items.icon(current ? Material.LODESTONE : Material.ENDER_PEARL, (current ? "&a" : "&b") + store.getString(k),
                    where, current ? "&7You are here." : "&eClick to travel (1 level)"), current || loc == null ? null : v -> {
                        if (!store.contains(k) || location(k) == null) {
                            Text.send(v, "&cThat waystone is no longer available.");
                            open(v, here, selected);
                        } else {
                            travel(v, location(k));
                        }
                    });
        }
        if (selected > 0) menu.set(45, Items.icon(Material.ARROW, "&ePrevious page"), v -> open(v, here, selected - 1));
        if (selected + 1 < pages) menu.set(53, Items.icon(Material.ARROW, "&eNext page"), v -> open(v, here, selected + 1));
        menu.open(p);
    }

    private void travel(Player p, Location to) {
        boolean free = p.getGameMode() == GameMode.CREATIVE;
        if (!free && p.getLevel() < 1) {
            Text.send(p, "&cYou need at least 1 experience level.");
            return;
        }
        if (!free) {
            p.setLevel(p.getLevel() - 1);
        }
        p.closeInventory();
        p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation(), 60, 0.5, 1, 0.5);
        Location destination = to.clone();
        destination.setYaw(p.getLocation().getYaw());
        p.teleportAsync(destination).whenComplete((success, error) -> Bukkit.getScheduler().runTask(SurvivalPlus.get(), () -> {
            if (!Boolean.TRUE.equals(success)) {
                if (!free) p.setLevel(p.getLevel() + 1);
                Text.send(p, free ? "&cTravel failed." : "&cTravel failed. Your level was returned.");
                return;
            }
            p.playSound(destination, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            destination.getWorld().spawnParticle(Particle.PORTAL, destination, 60, 0.5, 1, 0.5);
        }));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        String k = key(e.getBlock());
        if (e.getBlock().getType() == Material.LODESTONE && store.contains(k)) {
            store.set(k, null);
            save();
            e.setDropItems(false);
            if (e.getPlayer().getGameMode() != GameMode.CREATIVE) {
                e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation(), Items.make("waystone"));
            }
            Text.send(e.getPlayer(), "&7Waystone removed.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> store.contains(key(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> store.contains(key(b)));
    }

    private void save() {
        try {
            store.save(file);
        } catch (IOException ex) {
            SurvivalPlus.get().getLogger().severe("Could not save waystones.yml: " + ex.getMessage());
        }
    }
}
