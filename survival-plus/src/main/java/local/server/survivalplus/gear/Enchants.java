package local.server.survivalplus.gear;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Custom enchantments stored as "NAME=level;..." in the item's PDC and shown as lore lines.
 * They come from runes, which an anvil applies to gear.
 */
public final class Enchants implements Listener {
    public enum CE {
        LIFESTEAL(3, Enchants::melee, "Heal 5% of melee damage per level"),
        FROSTBITE(2, s -> melee(s) || bow(s), "Hits slow the target"),
        THUNDERSTRIKE(2, Enchants::melee, "8% chance per level to call lightning"),
        TELEKINESIS(1, s -> Tag.ITEMS_PICKAXES.isTagged(s.getType()) || Tag.ITEMS_AXES.isTagged(s.getType())
                || Tag.ITEMS_SHOVELS.isTagged(s.getType()), "Block drops go straight to your inventory"),
        EXPLOSIVE(2, Enchants::bow, "Arrows burst on impact"),
        SWIFTNESS(2, s -> Tag.ITEMS_FOOT_ARMOR.isTagged(s.getType()), "Speed while worn"),
        VITALITY(2, s -> Tag.ITEMS_CHEST_ARMOR.isTagged(s.getType()), "Slowly regenerate health"),
        WISDOM(2, s -> Tag.ITEMS_HEAD_ARMOR.isTagged(s.getType()), "+10% skill xp per level");

        public final int max;
        final Predicate<ItemStack> fits;
        final String description;

        CE(int max, Predicate<ItemStack> fits, String description) {
            this.max = max;
            this.fits = fits;
            this.description = description;
        }
    }

    private static NamespacedKey KEY;
    private static NamespacedKey LINES;
    private static NamespacedKey ARROW;

    public Enchants(SurvivalPlus plugin) {
        KEY = new NamespacedKey(plugin, "ce");
        LINES = new NamespacedKey(plugin, "ce_lines");
        ARROW = new NamespacedKey(plugin, "arrow_ce");
        for (CE ce : CE.values()) {
            for (int lvl = 1; lvl <= ce.max; lvl++) {
                Items.register("rune_" + ce.name().toLowerCase() + "_" + lvl, Material.PAPER,
                        "&dRune of " + Text.pretty(ce.name()) + " " + Text.roman(lvl), 30 * lvl, true,
                        "&7" + ce.description, "", "&eCombine with gear in an anvil.");
            }
        }
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickArmor, 60L, 60L);
    }

    static boolean melee(ItemStack s) {
        return Tag.ITEMS_SWORDS.isTagged(s.getType()) || Tag.ITEMS_AXES.isTagged(s.getType());
    }

    static boolean bow(ItemStack s) {
        return s.getType() == Material.BOW || s.getType() == Material.CROSSBOW;
    }

    public static ItemStack randomRune() {
        CE[] all = CE.values();
        CE ce = all[ThreadLocalRandom.current().nextInt(all.length)];
        int lvl = ThreadLocalRandom.current().nextInt(100) < 75 ? 1 : Math.min(2, ce.max);
        return Items.make("rune_" + ce.name().toLowerCase() + "_" + lvl);
    }

    public static Map<CE, Integer> get(ItemStack s) {
        Map<CE, Integer> out = new LinkedHashMap<>();
        if (s == null || !s.hasItemMeta()) {
            return out;
        }
        String raw = s.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String part : raw.split(";")) {
            String[] kv = part.split("=");
            try {
                out.put(CE.valueOf(kv[0]), Integer.parseInt(kv[1]));
            } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException ignored) {
                // Unknown or malformed entries from older versions are dropped.
            }
        }
        return out;
    }

    public static int level(ItemStack s, CE ce) {
        return get(s).getOrDefault(ce, 0);
    }

    public static void set(ItemStack s, Map<CE, Integer> ench) {
        s.editMeta(meta -> {
            StringBuilder raw = new StringBuilder();
            List<Component> newLines = new ArrayList<>();
            ench.forEach((ce, lvl) -> {
                raw.append(raw.isEmpty() ? "" : ";").append(ce.name()).append('=').append(lvl);
                newLines.add(Text.c("&b" + Text.pretty(ce.name()) + " " + Text.roman(lvl)));
            });
            int oldCount = meta.getPersistentDataContainer().getOrDefault(LINES, PersistentDataType.INTEGER, 0);
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.subList(0, Math.min(oldCount, lore.size())).clear();
            lore.addAll(0, newLines);
            meta.lore(lore);
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, raw.toString());
            meta.getPersistentDataContainer().set(LINES, PersistentDataType.INTEGER, newLines.size());
        });
    }

    static CE runeEnchant(ItemStack rune) {
        String id = Items.id(rune);
        if (id == null || !id.startsWith("rune_")) {
            return null;
        }
        String name = id.substring(5, id.lastIndexOf('_')).toUpperCase();
        return CE.valueOf(name);
    }

    static int runeLevel(ItemStack rune) {
        String id = Items.id(rune);
        return Integer.parseInt(id.substring(id.lastIndexOf('_') + 1));
    }

    // ---- acquisition ----

    @EventHandler
    public void onAnvil(PrepareAnvilEvent e) {
        ItemStack gear = e.getInventory().getFirstItem();
        ItemStack rune = e.getInventory().getSecondItem();
        CE ce = runeEnchant(rune);
        if (gear == null || ce == null || !ce.fits.test(gear)) {
            return;
        }
        Map<CE, Integer> current = get(gear);
        int lvl = runeLevel(rune);
        int now = current.getOrDefault(ce, 0);
        int result = now == lvl ? Math.min(ce.max, lvl + 1) : Math.max(now, lvl);
        if (result == now) {
            return;
        }
        ItemStack out = gear.clone();
        current.put(ce, result);
        set(out, current);
        e.setResult(out);
        e.getView().setRepairCost(3 + 2 * result);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEnchantTable(EnchantItemEvent e) {
        if (ThreadLocalRandom.current().nextInt(100) < 10 + e.getExpLevelCost() / 2) {
            ItemStack rune = randomRune();
            e.getEnchanter().getInventory().addItem(rune);
            Text.send(e.getEnchanter(), "&dThe table resonates... you received a " + Text.plain(rune.getItemMeta().displayName()) + "&d!");
        }
    }

    // ---- effects ----

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof LivingEntity victim)) {
            return;
        }
        if (e.getDamager() instanceof Player p && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            ItemStack weapon = p.getInventory().getItemInMainHand();
            Map<CE, Integer> ench = get(weapon);
            int life = ench.getOrDefault(CE.LIFESTEAL, 0);
            if (life > 0) {
                double max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
                p.setHealth(Math.min(max, p.getHealth() + e.getDamage() * 0.05 * life));
            }
            applyFrost(victim, ench.getOrDefault(CE.FROSTBITE, 0));
            int thunder = ench.getOrDefault(CE.THUNDERSTRIKE, 0);
            if (thunder > 0 && ThreadLocalRandom.current().nextInt(100) < 8 * thunder) {
                victim.getWorld().strikeLightningEffect(victim.getLocation());
                e.setDamage(e.getDamage() + 4);
            }
        } else if (e.getDamager() instanceof AbstractArrow arrow) {
            String raw = arrow.getPersistentDataContainer().get(ARROW, PersistentDataType.STRING);
            if (raw != null && raw.startsWith("FROSTBITE=")) {
                applyFrost(victim, Integer.parseInt(raw.substring(10)));
            }
        }
    }

    private static void applyFrost(LivingEntity victim, int lvl) {
        if (lvl > 0) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40 * lvl, lvl));
            victim.getWorld().spawnParticle(Particle.ITEM_SNOWBALL, victim.getLocation().add(0, 1, 0), 15, 0.4, 0.6, 0.4);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        Map<CE, Integer> ench = get(e.getBow());
        if (!(e.getProjectile() instanceof AbstractArrow arrow) || ench.isEmpty()) {
            return;
        }
        if (ench.containsKey(CE.EXPLOSIVE)) {
            arrow.getPersistentDataContainer().set(ARROW, PersistentDataType.STRING, "EXPLOSIVE=" + ench.get(CE.EXPLOSIVE));
        } else if (ench.containsKey(CE.FROSTBITE)) {
            arrow.getPersistentDataContainer().set(ARROW, PersistentDataType.STRING, "FROSTBITE=" + ench.get(CE.FROSTBITE));
        }
    }

    @EventHandler
    public void onArrowLand(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof AbstractArrow arrow)) {
            return;
        }
        String raw = arrow.getPersistentDataContainer().get(ARROW, PersistentDataType.STRING);
        if (raw != null && raw.startsWith("EXPLOSIVE=")) {
            int lvl = Integer.parseInt(raw.substring(10));
            arrow.getPersistentDataContainer().remove(ARROW);
            // No block damage: custom gear must never grief builds.
            arrow.getWorld().createExplosion(arrow.getLocation(), 1.0f + lvl * 0.5f, false, false, (org.bukkit.entity.Entity) arrow.getShooter());
            arrow.remove();
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onBlockDrops(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        if (level(p.getInventory().getItemInMainHand(), CE.TELEKINESIS) == 0) {
            return;
        }
        e.getItems().removeIf(item -> {
            p.getInventory().addItem(item.getItemStack()).values()
                    .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
            return true;
        });
    }

    public static int wisdom(Player p) {
        return level(p.getInventory().getHelmet(), CE.WISDOM);
    }

    private void tickArmor() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            int swift = level(p.getInventory().getBoots(), CE.SWIFTNESS);
            if (swift > 0) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, swift - 1, true, false));
            }
            int vit = level(p.getInventory().getChestplate(), CE.VITALITY);
            if (vit > 0 && !p.isDead()) {
                double max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
                p.setHealth(Math.min(max, p.getHealth() + 0.5 * vit));
            }
        }
    }
}
