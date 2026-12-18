package local.server.survivalplus.travel;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Backpack contents live server-side keyed by the backpack's unique id, so the item itself
 * never carries its inventory (no duplication by dropping it while open).
 */
public final class Backpacks implements Listener {
    private final File file;
    private final YamlConfiguration store;

    public Backpacks(SurvivalPlus plugin) {
        file = new File(plugin.getDataFolder(), "backpacks.yml");
        store = YamlConfiguration.loadConfiguration(file);
        Items.register("backpack", Material.CHEST, "&6Backpack", 0, true, "&7Right-click to open (27 slots).");
        Items.register("large_backpack", Material.ENDER_CHEST, "&6Large Backpack", 0, true, "&7Right-click to open (54 slots).");
    }

    static boolean isBackpack(ItemStack s) {
        String id = Items.id(s);
        return "backpack".equals(id) || "large_backpack".equals(id);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isBackpack(e.getItem())
                || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        ItemStack bag = e.getItem();
        String uid = Items.uid(bag);
        if (uid == null) {
            // Crafted backpacks get their id on first use (crafting results can't hold one per craft).
            ItemStack fresh = Items.makeUnique(Items.id(bag));
            fresh.setAmount(1);
            if (bag.getAmount() > 1) {
                bag.setAmount(bag.getAmount() - 1);
                p.getInventory().addItem(fresh).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
            } else {
                p.getInventory().setItemInMainHand(fresh);
            }
            bag = fresh;
            uid = Items.uid(fresh);
        }
        int rows = Items.is(bag, "large_backpack") ? 6 : 3;
        String key = uid;
        Menu menu = new Menu(rows, Items.is(bag, "large_backpack") ? "Large Backpack" : "Backpack")
                .editable(s -> !isBackpack(s), inv -> save(key, inv));
        List<?> saved = store.getList(key, List.of());
        for (int i = 0; i < saved.size() && i < rows * 9; i++) {
            if (saved.get(i) instanceof String enc && !enc.isEmpty()) {
                menu.getInventory().setItem(i, Items.decode(enc));
            }
        }
        menu.open(p);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1f, 1f);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isBackpack(e.getItemInHand())) {
            e.setCancelled(true);
        }
    }

    private void save(String key, Inventory inv) {
        List<String> out = new ArrayList<>();
        for (ItemStack s : inv.getContents()) {
            out.add(s == null || s.getType().isAir() ? "" : Items.encode(s));
        }
        store.set(key, out);
        try {
            store.save(file);
        } catch (IOException ex) {
            SurvivalPlus.get().getLogger().severe("Could not save backpacks.yml: " + ex.getMessage());
            Text.send(SurvivalPlus.get().getServer().getConsoleSender(), "&cBackpack save failed for " + key);
        }
    }
}
