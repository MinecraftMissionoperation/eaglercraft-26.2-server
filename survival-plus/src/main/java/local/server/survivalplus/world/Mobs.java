package local.server.survivalplus.world;

import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.econ.Economy;
import local.server.survivalplus.realms.Realm;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Elite monsters everywhere, plus themed monster variants inside each realm. */
public final class Mobs implements Listener {
    public static double damageMultiplier = 1.0;
    private static final org.bukkit.NamespacedKey VARIANT = Items.key("variant");
    private static final org.bukkit.NamespacedKey ELITE = Items.key("elite");
    /** Post-1.8 mobs that would show up wrongly on browser clients; realms replace them. */
    private static final Set<EntityType> MODERN = Set.of(EntityType.PIGLIN, EntityType.HOGLIN, EntityType.STRIDER, EntityType.ZOGLIN,
            EntityType.PHANTOM, EntityType.PIGLIN_BRUTE, EntityType.BOGGED, EntityType.BREEZE, EntityType.FOX, EntityType.GOAT);

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.SPAWNER) {
            return;
        }
        LivingEntity mob = e.getEntity();
        Realm realm = Realm.of(mob.getWorld());
        if (realm != null && MODERN.contains(mob.getType())) {
            e.setCancelled(true);
            if (realm == Realm.VOLCANIC_WASTES && ThreadLocalRandom.current().nextInt(3) == 0) {
                mob.getWorld().spawn(mob.getLocation(), Blaze.class, CreatureSpawnEvent.SpawnReason.NATURAL);
            }
            return;
        }
        if (!(mob instanceof Enemy) || !(mob instanceof Mob m)) {
            return;
        }
        if (realm != null) {
            variant(realm, m);
        }
        if (ThreadLocalRandom.current().nextInt(100) < 4) {
            elite(m);
        }
    }

    private static void variant(Realm realm, Mob m) {
        String name = switch (realm) {
            case ENCHANTED_FOREST -> m.getType() == EntityType.SPIDER ? "Silkweaver" : m.getType() == EntityType.WITCH ? "Forest Hag" : "Thornling";
            case FROZEN_WILDS -> m.getType() == EntityType.SKELETON || m.getType() == EntityType.STRAY ? "Frost Archer" : "Yeti";
            case DESERT_RUINS -> m.getType() == EntityType.SPIDER ? "Scorpion" : m.getType() == EntityType.SKELETON ? "Tomb Guard" : "Mummy";
            case SKYLANDS -> m.getType() == EntityType.SKELETON ? "Cloud Archer" : "Sky Raider";
            case VOLCANIC_WASTES -> m.getType() == EntityType.BLAZE ? "Ember Fiend" : "Cinder Brute";
            case UNDERGROUND_KINGDOM -> m.getType() == EntityType.SKELETON ? "Royal Crossbowman" : m.getType() == EntityType.CREEPER ? "Rumbler" : "Kingdom Guard";
            case CORRUPTED_REALM -> m.getType() == EntityType.ENDERMAN ? "Voidwalker" : "Voidling";
        };
        m.customName(Text.c("&7" + name));
        m.getPersistentDataContainer().set(VARIANT, PersistentDataType.STRING, realm.name());
        double hp = m.getAttribute(Attribute.MAX_HEALTH).getBaseValue() * (1.2 + realm.ordinal() * 0.15);
        m.getAttribute(Attribute.MAX_HEALTH).setBaseValue(hp);
        m.setHealth(hp);
        EntityEquipment eq = m.getEquipment();
        switch (realm) {
            case ENCHANTED_FOREST -> dye(eq, Color.fromRGB(0x3f7f2a));
            case FROZEN_WILDS -> dye(eq, Color.WHITE);
            case DESERT_RUINS -> dye(eq, Color.fromRGB(0xd8c48a));
            case UNDERGROUND_KINGDOM -> {
                eq.setHelmet(new ItemStack(Material.IRON_HELMET));
                eq.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
                if (m.getType() == EntityType.ZOMBIE) {
                    eq.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                }
                eq.setHelmetDropChance(0.02f);
                eq.setChestplateDropChance(0.02f);
            }
            default -> {
            }
        }
    }

    private static void dye(EntityEquipment eq, Color color) {
        if (eq == null) {
            return;
        }
        ItemStack helmet = new ItemStack(Material.LEATHER_HELMET);
        helmet.editMeta(LeatherArmorMeta.class, lm -> lm.setColor(color));
        ItemStack chest = new ItemStack(Material.LEATHER_CHESTPLATE);
        chest.editMeta(LeatherArmorMeta.class, lm -> lm.setColor(color));
        eq.setHelmet(helmet);
        eq.setChestplate(chest);
        eq.setHelmetDropChance(0f);
        eq.setChestplateDropChance(0f);
    }

    private static void elite(Mob m) {
        m.getPersistentDataContainer().set(ELITE, PersistentDataType.BYTE, (byte) 1);
        String base = m.customName() == null ? Text.pretty(m.getType().name()) : Text.plain(m.customName());
        m.customName(Text.c("&6Elite " + base));
        m.setCustomNameVisible(true);
        double hp = m.getAttribute(Attribute.MAX_HEALTH).getBaseValue() * 2.5;
        m.getAttribute(Attribute.MAX_HEALTH).setBaseValue(hp);
        m.setHealth(hp);
        if (m.getAttribute(Attribute.ATTACK_DAMAGE) != null) {
            m.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(m.getAttribute(Attribute.ATTACK_DAMAGE).getBaseValue() * 1.5);
        }
        m.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, 0, false, false));
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || !(e.getDamager() instanceof LivingEntity attacker)) {
            return;
        }
        e.setDamage(e.getDamage() * damageMultiplier);
        String variant = attacker.getPersistentDataContainer().get(VARIANT, PersistentDataType.STRING);
        if (variant == null) {
            return;
        }
        switch (Realm.valueOf(variant)) {
            case ENCHANTED_FOREST -> p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 40, 0));
            case FROZEN_WILDS -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
            case DESERT_RUINS -> p.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 100, 1));
            case VOLCANIC_WASTES -> p.setFireTicks(60);
            case CORRUPTED_REALM -> p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 0));
            case UNDERGROUND_KINGDOM -> p.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 80, 0));
            case SKYLANDS -> p.setVelocity(p.getVelocity().setY(0.6));
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer == null) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        boolean elite = e.getEntity().getPersistentDataContainer().has(ELITE);
        boolean variant = e.getEntity().getPersistentDataContainer().has(VARIANT);
        if (elite) {
            Economy.give(killer, r.nextInt(10, 26));
        }
        if ((elite && r.nextInt(100) < 25) || (variant && r.nextInt(100) < 6)) {
            e.getDrops().add(Items.make("essence_shard"));
        }
    }
}
