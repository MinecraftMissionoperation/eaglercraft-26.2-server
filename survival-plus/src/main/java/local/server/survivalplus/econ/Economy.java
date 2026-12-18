package local.server.survivalplus.econ;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Coins, selling, and a player market (listings persist in market.yml). */
public final class Economy implements Listener {
    public static double coinMultiplier = 1.0;
    private static final Map<Material, Integer> PRICES = new EnumMap<>(Material.class);
    private static final int MAX_LISTINGS = 10;
    private final File marketFile;
    private final YamlConfiguration market;

    static {
        price(1, Material.COBBLESTONE, Material.DIRT, Material.SAND, Material.GRAVEL, Material.ROTTEN_FLESH, Material.WHEAT_SEEDS);
        price(2, Material.COAL, Material.BONE, Material.STRING, Material.WHEAT, Material.CARROT, Material.POTATO,
                Material.BEETROOT, Material.ARROW, Material.SPIDER_EYE, Material.OAK_LOG, Material.SPRUCE_LOG,
                Material.BIRCH_LOG, Material.JUNGLE_LOG, Material.ACACIA_LOG, Material.DARK_OAK_LOG, Material.COD,
                Material.SUGAR_CANE, Material.PUMPKIN, Material.MELON_SLICE, Material.COPPER_INGOT);
        price(4, Material.SALMON, Material.GUNPOWDER, Material.LEATHER, Material.FEATHER, Material.REDSTONE, Material.NETHER_WART);
        price(6, Material.IRON_INGOT, Material.LAPIS_LAZULI, Material.QUARTZ, Material.TROPICAL_FISH, Material.PUFFERFISH, Material.SLIME_BALL);
        price(10, Material.GOLD_INGOT, Material.ENDER_PEARL, Material.BLAZE_ROD, Material.GHAST_TEAR);
        price(40, Material.DIAMOND, Material.EMERALD);
        price(150, Material.NETHERITE_SCRAP);
    }

    private static void price(int coins, Material... mats) {
        for (Material m : mats) {
            PRICES.put(m, coins);
        }
    }

    public Economy(SurvivalPlus plugin) {
        marketFile = new File(plugin.getDataFolder(), "market.yml");
        market = YamlConfiguration.loadConfiguration(marketFile);
        plugin.command("balance", (s, args) -> {
            if (args.length == 1) {
                OfflinePlayer other = Bukkit.getOfflinePlayerIfCached(args[0]);
                if (other == null) {
                    Text.send(s, "&cUnknown player.");
                } else {
                    Text.send(s, "&6" + other.getName() + "&e has &6" + coins(other) + " coins&e.");
                }
            } else if (s instanceof Player p) {
                Text.send(p, "&eYou have &6" + coins(p) + " coins&e.");
            }
        });
        plugin.command("pay", (s, args) -> {
            if (!(s instanceof Player p) || args.length != 2) {
                Text.send(s, "&cUsage: /pay <player> <amount>");
                return;
            }
            Player to = Bukkit.getPlayerExact(args[0]);
            long amount;
            try {
                amount = Long.parseLong(args[1]);
            } catch (NumberFormatException ex) {
                amount = -1;
            }
            if (to == null || to == p || amount <= 0) {
                Text.send(p, "&cThe player must be online and the amount positive.");
            } else if (!canCredit(to, amount)) {
                Text.send(p, "&cThat player's balance cannot hold this amount.");
            } else if (!take(p, amount)) {
                Text.send(p, "&cYou don't have " + amount + " coins.");
            } else {
                give(to, amount);
                Text.send(p, "&aSent &6" + amount + " coins&a to " + to.getName() + ".");
                Text.send(to, "&aReceived &6" + amount + " coins&a from " + p.getName() + ".");
            }
        });
        plugin.command("sell", (s, args) -> {
            if (!(s instanceof Player p)) {
                return;
            }
            ItemStack hand = p.getInventory().getItemInMainHand();
            long value = sellValue(hand);
            if (value <= 0) {
                Text.send(p, "&cThat item can't be sold here. Try /market.");
                return;
            }
            p.getInventory().setItemInMainHand(null);
            give(p, value);
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
            Text.send(p, "&aSold for &6" + value + " coins&a.");
        });
        plugin.command("market", (s, args) -> {
            if (!(s instanceof Player p)) {
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("sell")) {
                listHeld(p, args[1]);
            } else {
                openMarket(p, 0);
            }
        });
    }

    public static long coins(OfflinePlayer p) {
        return Data.of(p).getLong("coins");
    }

    public static void give(OfflinePlayer p, long amount) {
        YamlConfiguration y = Data.of(p);
        if (!Money.canAdd(y.getLong("coins"), amount)) throw new IllegalArgumentException("Invalid coin credit");
        y.set("coins", y.getLong("coins") + amount);
        long earned = y.getLong("stats.coins_earned");
        y.set("stats.coins_earned", Money.canAdd(earned, amount) ? earned + amount : Long.MAX_VALUE);
        if (!p.isOnline()) {
            Data.saveOffline(p.getUniqueId());
        }
    }

    private static boolean canCredit(OfflinePlayer p, long amount) {
        boolean result = Money.canAdd(coins(p), amount);
        if (!p.isOnline()) Data.saveOffline(p.getUniqueId());
        return result;
    }

    public static boolean take(Player p, long amount) {
        YamlConfiguration y = Data.of(p);
        if (amount < 0 || y.getLong("coins") < amount) {
            return false;
        }
        y.set("coins", y.getLong("coins") - amount);
        return true;
    }

    public static long sellValue(ItemStack s) {
        if (s == null || s.getType().isAir()) {
            return 0;
        }
        int custom = Items.value(s);
        if (custom > 0) {
            return (long) custom * s.getAmount();
        }
        if (Items.id(s) != null) {
            return 0;
        }
        return (long) PRICES.getOrDefault(s.getType(), 0) * s.getAmount();
    }

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer != null && e.getEntity() instanceof Enemy) {
            give(killer, Math.round(ThreadLocalRandom.current().nextInt(1, 4) * coinMultiplier));
        }
    }

    // ---- market ----

    private void listHeld(Player p, String priceArg) {
        long price;
        try {
            price = Long.parseLong(priceArg);
        } catch (NumberFormatException ex) {
            price = 0;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (price <= 0 || hand.getType().isAir()) {
            Text.send(p, "&cHold an item and use /market sell <price>.");
            return;
        }
        long mine = sectionKeys().stream().filter(k -> p.getUniqueId().toString().equals(market.getString(k + ".seller"))).count();
        if (mine >= MAX_LISTINGS) {
            Text.send(p, "&cYou already have " + MAX_LISTINGS + " listings.");
            return;
        }
        String id = UUID.randomUUID().toString();
        market.set(id + ".seller", p.getUniqueId().toString());
        market.set(id + ".name", p.getName());
        market.set(id + ".price", price);
        market.set(id + ".item", Items.encode(hand));
        p.getInventory().setItemInMainHand(null);
        saveMarket();
        Text.send(p, "&aListed for &6" + price + " coins&a. Click your listing in /market to take it back.");
    }

    private List<String> sectionKeys() {
        ConfigurationSection root = market.getRoot();
        return root == null ? List.of() : new ArrayList<>(root.getKeys(false));
    }

    private void openMarket(Player p, int page) {
        List<String> keys = sectionKeys();
        page = Math.max(0, Math.min(page, Math.max(0, (keys.size() - 1) / 45)));
        final int selected = page;
        Menu menu = new Menu(6, "Market (" + (page + 1) + ")");
        int start = page * 45;
        for (int i = 0; i < 45 && start + i < keys.size(); i++) {
            String id = keys.get(start + i);
            ItemStack icon = Items.decode(market.getString(id + ".item"));
            ItemMeta m = icon.getItemMeta();
            List<net.kyori.adventure.text.Component> lore = m.lore() == null ? new ArrayList<>() : new ArrayList<>(m.lore());
            lore.add(Text.c("&8----------"));
            lore.add(Text.c("&ePrice: &6" + market.getLong(id + ".price") + " coins"));
            lore.add(Text.c("&7Seller: " + market.getString(id + ".name")));
            m.lore(lore);
            icon.setItemMeta(m);
            menu.set(i, icon, viewer -> buy(viewer, id, selected));
        }
        if (page > 0) {
            menu.set(45, Items.icon(Material.ARROW, "&ePrevious page"), v -> openMarket(v, selected - 1));
        }
        if (start + 45 < keys.size()) {
            menu.set(53, Items.icon(Material.ARROW, "&eNext page"), v -> openMarket(v, selected + 1));
        }
        menu.set(49, Items.icon(Material.GOLD_INGOT, "&6Your coins: " + coins(p), "&7/market sell <price> to list", "&7the item in your hand."), null);
        menu.open(p);
    }

    private void buy(Player p, String id, int page) {
        if (!market.contains(id)) {
            Text.send(p, "&cThat listing is gone.");
            openMarket(p, page);
            return;
        }
        ItemStack item = Items.decode(market.getString(id + ".item"));
        UUID seller = UUID.fromString(market.getString(id + ".seller"));
        long price = market.getLong(id + ".price");
        if (!seller.equals(p.getUniqueId())) {
            OfflinePlayer recipient = Bukkit.getOfflinePlayer(seller);
            if (price <= 0 || !canCredit(recipient, price)) {
                Text.send(p, "&cThis listing cannot be purchased. Its seller can remove it.");
                return;
            }
            if (!take(p, price)) {
                Text.send(p, "&cYou need " + price + " coins.");
                return;
            }
            give(recipient, price);
            Player online = Bukkit.getPlayer(seller);
            if (online != null) {
                Text.send(online, "&a" + p.getName() + " bought your listing for &6" + price + " coins&a.");
            }
        }
        market.set(id, null);
        saveMarket();
        p.getInventory().addItem(item).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
        Text.send(p, seller.equals(p.getUniqueId()) ? "&eListing removed." : "&aBought for &6" + price + " coins&a.");
        openMarket(p, page);
    }

    private void saveMarket() {
        try {
            market.save(marketFile);
        } catch (IOException e) {
            SurvivalPlus.get().getLogger().severe("Could not save market.yml: " + e.getMessage());
        }
    }
}
