package local.server.survivalplus.pets;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Ocelot;
import org.bukkit.entity.Player;
import org.bukkit.entity.Rabbit;
import org.bukkit.entity.SkeletonHorse;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Following pets with small buffs, and whistle-summoned mounts. Both use 1.8-era mobs only. */
public final class Pets implements Listener {
    enum PetType {
        BUNNY(Rabbit.class, PotionEffectType.JUMP_BOOST, "Bunny"), KITTEN(Ocelot.class, PotionEffectType.NIGHT_VISION, "Kitten"),
        PUP(Wolf.class, PotionEffectType.STRENGTH, "Pup"), CHICK(Chicken.class, PotionEffectType.SATURATION, "Chick");
        final Class<? extends Mob> type;
        final PotionEffectType buff;
        final String name;

        PetType(Class<? extends Mob> type, PotionEffectType buff, String name) {
            this.type = type;
            this.buff = buff;
            this.name = name;
        }
    }

    private final Map<UUID, Mob> pets = new HashMap<>();
    private final Map<UUID, AbstractHorse> mounts = new HashMap<>();
    private static final org.bukkit.NamespacedKey OWNED = Items.key("summoned");

    public Pets(SurvivalPlus plugin) {
        for (PetType t : PetType.values()) {
            Items.register("pet_charm_" + t.name().toLowerCase(), Material.NAME_TAG, "&dPet Charm: " + t.name, 0, true,
                    "&7Right-click to summon or dismiss.", "&7Grants " + Text.pretty(t.buff.getKey().getKey().toUpperCase()) + " nearby.");
        }
        Items.register("mount_whistle", Material.GOLDEN_HORSE_ARMOR, "&6Mount Whistle", 0, true, "&7Right-click to call your steed.");
        Items.register("spectral_whistle", Material.DIAMOND_HORSE_ARMOR, "&5Spectral Whistle", 0, true,
                "&7Calls a swift spectral steed.", "&8Gift of the Void Sovereign");
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        // Summoned entities never outlive a restart.
        for (org.bukkit.World w : Bukkit.getWorlds()) {
            w.getEntities().stream().filter(en -> en.getPersistentDataContainer().has(OWNED)).forEach(Entity::remove);
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        String id = Items.id(e.getItem());
        if (id == null) {
            return;
        }
        Player p = e.getPlayer();
        if (id.startsWith("pet_charm_")) {
            e.setCancelled(true);
            PetType type = PetType.valueOf(id.substring(10).toUpperCase());
            Mob current = pets.remove(p.getUniqueId());
            if (current != null) {
                current.remove();
                Data.of(p).set("pet", null);
                if (current.getType().getEntityClass() == type.type) {
                    Text.send(p, "&7Your " + type.name + " goes home.");
                    return;
                }
            }
            Data.of(p).set("pet", type.name());
            summonPet(p, type);
        } else if (id.equals("mount_whistle") || id.equals("spectral_whistle")) {
            e.setCancelled(true);
            AbstractHorse old = mounts.remove(p.getUniqueId());
            if (old != null) {
                old.remove();
            }
            summonMount(p, id.equals("spectral_whistle"));
        }
    }

    private void summonPet(Player p, PetType type) {
        Mob pet = p.getWorld().spawn(p.getLocation(), type.type, m -> {
            m.customName(Text.c("&d" + p.getName() + "'s " + type.name));
            m.setCustomNameVisible(true);
            m.setInvulnerable(true);
            m.setPersistent(false);
            m.setRemoveWhenFarAway(false);
            m.getPersistentDataContainer().set(OWNED, PersistentDataType.STRING, p.getUniqueId().toString());
            if (m instanceof Ageable a) {
                a.setBaby();
                a.setAgeLock(true);
            }
        });
        pets.put(p.getUniqueId(), pet);
        p.playSound(p.getLocation(), Sound.ENTITY_CAT_AMBIENT, 1f, 1.5f);
    }

    private void summonMount(Player p, boolean spectral) {
        Class<? extends AbstractHorse> cls = spectral ? SkeletonHorse.class : Horse.class;
        AbstractHorse horse = p.getWorld().spawn(p.getLocation(), cls, h -> {
            h.setTamed(true);
            h.setOwner(p);
            h.setAdult();
            h.getInventory().setSaddle(new ItemStack(Material.SADDLE));
            h.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(spectral ? 0.4 : 0.32);
            h.getAttribute(Attribute.JUMP_STRENGTH).setBaseValue(spectral ? 1.0 : 0.85);
            h.getAttribute(Attribute.MAX_HEALTH).setBaseValue(30);
            h.setHealth(30);
            h.setPersistent(false);
            h.customName(Text.c((spectral ? "&5" : "&6") + p.getName() + "'s Steed"));
            h.getPersistentDataContainer().set(OWNED, PersistentDataType.STRING, p.getUniqueId().toString());
        });
        horse.addPassenger(p);
        mounts.put(p.getUniqueId(), horse);
        p.playSound(p.getLocation(), Sound.ENTITY_HORSE_AMBIENT, 1f, 1f);
    }

    private void tick() {
        pets.forEach((owner, pet) -> {
            Player p = Bukkit.getPlayer(owner);
            if (p == null || !pet.isValid()) {
                return;
            }
            Location to = p.getLocation();
            if (pet.getWorld() != to.getWorld() || pet.getLocation().distanceSquared(to) > 400) {
                pet.teleport(to);
            } else if (pet.getLocation().distanceSquared(to) > 9) {
                pet.getPathfinder().moveTo(to, 1.4);
            }
            if (pet.getLocation().distanceSquared(to) < 256) {
                int amp = 0;
                int dur = pet instanceof Chicken ? 2 : 60;
                if (!(pet instanceof Chicken) || p.getFoodLevel() < 18) {
                    p.addPotionEffect(new PotionEffect(PetType.valueOf(Data.of(p).getString("pet", "BUNNY")).buff, dur, amp, true, false));
                }
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        String type = Data.of(e.getPlayer()).getString("pet");
        if (type != null) {
            summonPet(e.getPlayer(), PetType.valueOf(type));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Mob pet = pets.remove(e.getPlayer().getUniqueId());
        if (pet != null) {
            pet.remove();
        }
        AbstractHorse horse = mounts.remove(e.getPlayer().getUniqueId());
        if (horse != null) {
            horse.remove();
        }
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (e.getDismounted() instanceof AbstractHorse h && h.getPersistentDataContainer().has(OWNED)) {
            mounts.values().remove(h);
            Bukkit.getScheduler().runTask(SurvivalPlus.get(), h::remove);
        }
    }

    @EventHandler
    public void onPetDamage(EntityDamageEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(OWNED) && !(e.getEntity() instanceof AbstractHorse)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPetTarget(EntityTargetEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(OWNED) && !(e.getEntity() instanceof AbstractHorse)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPetInteract(PlayerInteractEntityEvent e) {
        if (e.getRightClicked().getPersistentDataContainer().has(OWNED) && !(e.getRightClicked() instanceof AbstractHorse)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(OWNED)) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }
}
