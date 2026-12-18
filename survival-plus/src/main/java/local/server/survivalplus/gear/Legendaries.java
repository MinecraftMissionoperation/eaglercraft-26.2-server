package local.server.survivalplus.gear;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.quests.Quests;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Boss;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Eight boss-tier items. Their powers run here; Bosses drops them and Recipes forges them from essence. */
public final class Legendaries implements Listener {
    public static final List<String> ALL = List.of("verdant_edge", "frostfang", "sunscar_bow", "galewalker_boots",
            "magmaheart_plate", "kingsguard_helm", "void_reaver", "warlord_cleaver");

    public Legendaries(SurvivalPlus plugin) {
        reg("verdant_edge", Material.DIAMOND_SWORD, "&2&lVerdant Edge", Map.of(Enchantment.SHARPNESS, 3, Enchantment.UNBREAKING, 3),
                "&7Hits poison foes; kills mend you.", "&8Grove Warden's heartwood");
        reg("frostfang", Material.DIAMOND_AXE, "&b&lFrostfang", Map.of(Enchantment.SHARPNESS, 3, Enchantment.UNBREAKING, 3),
                "&7Hits freeze foes in place.", "&8Shard of the Frost Monarch");
        reg("sunscar_bow", Material.BOW, "&6&lSunscar Bow", Map.of(Enchantment.POWER, 4, Enchantment.FLAME, 1, Enchantment.UNBREAKING, 3),
                "&7Arrows may erupt in solar fire.", "&8Relic of the Sand Pharaoh");
        reg("galewalker_boots", Material.DIAMOND_BOOTS, "&f&lGalewalker Boots", Map.of(Enchantment.FEATHER_FALLING, 4, Enchantment.PROTECTION, 3),
                "&7Swift and light as the wind.", "&8Plumes of the Tempest Seraph");
        reg("magmaheart_plate", Material.DIAMOND_CHESTPLATE, "&c&lMagmaheart Plate", Map.of(Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 3),
                "&7Immune to fire; attackers burn.", "&8Core of the Inferno Titan");
        reg("kingsguard_helm", Material.GOLDEN_HELMET, "&e&lKingsguard Helm", Map.of(Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 5),
                "&7Resistance and darkvision.", "&8Crown of the Deep King");
        reg("void_reaver", Material.NETHERITE_SWORD, "&5&lVoid Reaver", Map.of(Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 5),
                "&7Drains life, withers foes,", "&7and may unmake the weak.", "&8Shard of the Void Sovereign");
        reg("warlord_cleaver", Material.IRON_AXE, "&4&lWarlord's Cleaver", Map.of(Enchantment.SHARPNESS, 4, Enchantment.KNOCKBACK, 1),
                "&7Each swing cleaves nearby foes.", "&8Trophy of Warlord Grakk");
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickWorn, 40L, 40L);
    }

    private static void reg(String id, Material mat, String name, Map<Enchantment, Integer> ench, String... lore) {
        String[] full = new String[lore.length + 2];
        System.arraycopy(lore, 0, full, 0, lore.length);
        full[lore.length] = "";
        full[lore.length + 1] = "&6&lLEGENDARY";
        Items.register(id, mat, name, 0, false, List.of(full), (ItemMeta m) -> {
            ench.forEach((e, l) -> m.addEnchant(e, l, true));
            m.setUnbreakable(false);
        });
    }

    private static String held(Player p) {
        return Items.id(p.getInventory().getItemInMainHand());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Player victim && Items.is(victim.getInventory().getChestplate(), "magmaheart_plate")
                && e.getDamager() instanceof LivingEntity attacker) {
            attacker.setFireTicks(80);
        }
        if (!(e.getDamager() instanceof Player p) || e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || !(e.getEntity() instanceof LivingEntity victim)) {
            return;
        }
        String id = held(p);
        if (id == null) {
            return;
        }
        switch (id) {
            case "verdant_edge" -> {
                victim.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 60, 1));
                if (victim.getHealth() - e.getFinalDamage() <= 0) {
                    heal(p, 3);
                }
            }
            case "frostfang" -> {
                victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 2));
                if (ThreadLocalRandom.current().nextInt(100) < 15) {
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 6));
                    victim.getWorld().spawnParticle(Particle.ITEM_SNOWBALL, victim.getLocation().add(0, 1, 0), 30, 0.4, 0.8, 0.4);
                }
            }
            case "void_reaver" -> {
                heal(p, e.getDamage() * 0.15);
                victim.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1));
                double max = victim.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
                if (!(victim instanceof Boss) && !victim.getPersistentDataContainer().has(Items.key("boss"))
                        && victim.getHealth() < max * 0.2 && ThreadLocalRandom.current().nextInt(100) < 5) {
                    e.setDamage(victim.getHealth() + 100);
                    victim.getWorld().spawnParticle(Particle.PORTAL, victim.getLocation(), 60, 0.5, 1, 0.5);
                }
            }
            case "warlord_cleaver" -> {
                for (Entity near : victim.getNearbyEntities(2.5, 1.5, 2.5)) {
                    if (near instanceof Enemy && near instanceof LivingEntity le && near != victim) {
                        le.damage(e.getDamage() * 0.4, p);
                    }
                }
                victim.getWorld().spawnParticle(Particle.CRIT, victim.getLocation().add(0, 1, 0), 20, 1.2, 0.3, 1.2);
            }
            default -> {
            }
        }
    }

    private static void heal(Player p, double amount) {
        double max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
        p.setHealth(Math.min(max, p.getHealth() + amount));
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (Items.is(e.getBow(), "sunscar_bow") && e.getProjectile() instanceof AbstractArrow a) {
            a.getPersistentDataContainer().set(Items.key("sunscar"), PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler
    public void onLand(ProjectileHitEvent e) {
        if (e.getEntity() instanceof AbstractArrow a && a.getPersistentDataContainer().has(Items.key("sunscar"))
                && ThreadLocalRandom.current().nextInt(100) < 25) {
            a.getPersistentDataContainer().remove(Items.key("sunscar"));
            a.getWorld().createExplosion(a.getLocation(), 1.5f, false, false, (Entity) a.getShooter());
            a.getWorld().spawnParticle(Particle.FLAME, a.getLocation(), 40, 1, 1, 1, 0.05);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFire(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && Items.is(p.getInventory().getChestplate(), "magmaheart_plate")
                && (e.getCause() == EntityDamageEvent.DamageCause.FIRE || e.getCause() == EntityDamageEvent.DamageCause.FIRE_TICK
                || e.getCause() == EntityDamageEvent.DamageCause.LAVA || e.getCause() == EntityDamageEvent.DamageCause.HOT_FLOOR)) {
            e.setCancelled(true);
            p.setFireTicks(0);
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && ALL.contains(Items.id(e.getItem().getItemStack()))) {
            Quests.unlock(p, "LEGEND");
        }
    }

    @EventHandler
    public void onCraft(CraftItemEvent e) {
        if (e.getWhoClicked() instanceof Player p && ALL.contains(Items.id(e.getRecipe().getResult()))) {
            Quests.unlock(p, "LEGEND");
        }
    }

    private void tickWorn() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (Items.is(p.getInventory().getBoots(), "galewalker_boots")) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 0, true, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 60, 1, true, false));
            }
            if (Items.is(p.getInventory().getHelmet(), "kingsguard_helm")) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 60, 0, true, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 300, 0, true, false));
            }
            if (Items.is(p.getInventory().getChestplate(), "magmaheart_plate")) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 60, 0, true, false));
            }
        }
    }
}
