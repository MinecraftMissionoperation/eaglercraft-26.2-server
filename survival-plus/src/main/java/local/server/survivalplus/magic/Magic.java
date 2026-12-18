package local.server.survivalplus.magic;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.skills.Skills;
import local.server.survivalplus.skills.Skills.Perk;
import local.server.survivalplus.skills.Skills.Skill;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.SmallFireball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The Arcane Wand: right-click casts, sneak + right-click cycles spells. Mana shows on the action bar. */
public final class Magic implements Listener {
    public enum Spell {
        FIREBALL(0, 20, "&6"), HEAL(3, 35, "&a"), BLINK(5, 30, "&d"), FROST_NOVA(8, 45, "&b"),
        CHAIN_LIGHTNING(12, 60, "&e"), METEOR(-1, 90, "&c");
        final int level;
        final int cost;
        final String color;

        Spell(int level, int cost, String color) {
            this.level = level;
            this.cost = cost;
            this.color = color;
        }

        boolean known(Player p) {
            return level < 0 ? Skills.rank(p, Perk.ARCHMAGE) > 0 : Skills.level(p, Skill.MAGIC) >= level;
        }
    }

    private final Map<UUID, Double> mana = new HashMap<>();
    private final Map<UUID, Spell> selected = new HashMap<>();

    public Magic(SurvivalPlus plugin) {
        Items.register("arcane_wand", Material.BLAZE_ROD, "&5Arcane Wand", 0, true,
                "&7Right-click: cast the selected spell", "&7Sneak + right-click: change spell", "",
                "&8Spells unlock with your Magic skill.");
        Bukkit.getScheduler().runTaskTimer(plugin, this::regen, 20L, 20L);
    }

    public static double maxMana(Player p) {
        return 100 + 25 * Skills.rank(p, Perk.MANA_POOL);
    }

    private void regen() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            double rate = 2 * (Skills.rank(p, Perk.CHANNELING) > 0 ? 1.75 : 1);
            double now = Math.min(maxMana(p), mana.getOrDefault(p.getUniqueId(), maxMana(p)) + rate);
            mana.put(p.getUniqueId(), now);
            if (Items.is(p.getInventory().getItemInMainHand(), "arcane_wand")) {
                hud(p);
            }
        }
    }

    private void hud(Player p) {
        Spell s = selected.getOrDefault(p.getUniqueId(), Spell.FIREBALL);
        int m = (int) Math.floor(mana.getOrDefault(p.getUniqueId(), maxMana(p)));
        p.sendActionBar(Text.c(s.color + Text.pretty(s.name()) + " &7(" + s.cost + ")   &9Mana " + m + "/" + (int) maxMana(p)));
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || !Items.is(e.getItem(), "arcane_wand")
                || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        e.setCancelled(true);
        if (p.isSneaking()) {
            cycle(p);
            return;
        }
        Spell s = selected.getOrDefault(p.getUniqueId(), Spell.FIREBALL);
        if (!s.known(p)) {
            cycle(p);
            return;
        }
        double m = mana.getOrDefault(p.getUniqueId(), maxMana(p));
        if (m < s.cost) {
            p.playSound(p.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.5f, 1.5f);
            hud(p);
            return;
        }
        if (cast(p, s)) {
            mana.put(p.getUniqueId(), m - s.cost);
            Skills.addXp(p, Skill.MAGIC, s.cost / 2);
        }
        hud(p);
    }

    private void cycle(Player p) {
        Spell[] all = Spell.values();
        int start = selected.getOrDefault(p.getUniqueId(), Spell.FIREBALL).ordinal();
        for (int i = 1; i <= all.length; i++) {
            Spell next = all[(start + i) % all.length];
            if (next.known(p)) {
                selected.put(p.getUniqueId(), next);
                break;
            }
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.5f);
        hud(p);
    }

    private boolean cast(Player p, Spell s) {
        Location eye = p.getEyeLocation();
        switch (s) {
            case FIREBALL -> {
                SmallFireball f = p.launchProjectile(SmallFireball.class, eye.getDirection().multiply(1.5));
                f.setIsIncendiary(false);
                p.playSound(eye, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.2f);
            }
            case HEAL -> {
                heal(p, 6);
                for (Entity near : p.getNearbyEntities(6, 3, 6)) {
                    if (near instanceof Player ally) {
                        heal(ally, 4);
                    }
                }
                p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2, 0), 12, 1.5, 0.5, 1.5);
                p.playSound(eye, Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 2f);
            }
            case BLINK -> {
                RayTraceResult hit = p.getWorld().rayTraceBlocks(eye, eye.getDirection(), 12);
                Location to = hit == null ? eye.clone().add(eye.getDirection().multiply(12))
                        : hit.getHitPosition().toLocation(p.getWorld()).subtract(eye.getDirection().multiply(1.2));
                to.setY(Math.floor(to.getY()));
                Block feet = to.getBlock();
                if (!feet.isPassable() || !feet.getRelative(0, 1, 0).isPassable()) {
                    return false;
                }
                to.setYaw(p.getLocation().getYaw());
                to.setPitch(p.getLocation().getPitch());
                p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation(), 40, 0.4, 1, 0.4);
                p.teleport(to);
                p.setFallDistance(0);
                p.playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
            }
            case FROST_NOVA -> {
                for (Entity near : p.getNearbyEntities(5, 3, 5)) {
                    if (near instanceof Enemy && near instanceof LivingEntity le) {
                        le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 2));
                        le.damage(4, p);
                    }
                }
                for (int i = 0; i < 32; i++) {
                    double a = Math.PI * 2 * i / 32;
                    p.getWorld().spawnParticle(Particle.ITEM_SNOWBALL, p.getLocation().add(Math.cos(a) * 4, 0.3, Math.sin(a) * 4), 2);
                }
                p.playSound(eye, Sound.BLOCK_GLASS_BREAK, 1f, 0.7f);
            }
            case CHAIN_LIGHTNING -> {
                int struck = 0;
                for (Entity near : p.getNearbyEntities(10, 5, 10)) {
                    if (struck < 3 && near instanceof Enemy && near instanceof LivingEntity le) {
                        le.getWorld().strikeLightningEffect(le.getLocation());
                        le.damage(6, p);
                        struck++;
                    }
                }
                if (struck == 0) {
                    return false;
                }
            }
            case METEOR -> {
                RayTraceResult hit = p.getWorld().rayTraceBlocks(eye, eye.getDirection(), 40);
                if (hit == null) {
                    return false;
                }
                Location target = hit.getHitPosition().toLocation(p.getWorld());
                Fireball f = p.getWorld().spawn(target.clone().add(0, 25, 0), Fireball.class, fb -> {
                    fb.setDirection(new Vector(0, -1, 0));
                    fb.setYield(0);
                    fb.setIsIncendiary(false);
                    fb.setShooter(p);
                    fb.getPersistentDataContainer().set(Items.key("meteor"), PersistentDataType.BYTE, (byte) 1);
                });
                f.setVelocity(new Vector(0, -1.5, 0));
                p.playSound(eye, Sound.ENTITY_WITHER_SHOOT, 1f, 0.8f);
            }
        }
        return true;
    }

    private static void heal(Player p, double amount) {
        double max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
        p.setHealth(Math.min(max, p.getHealth() + amount));
    }

    @EventHandler
    public void onMeteor(ProjectileHitEvent e) {
        if (e.getEntity() instanceof Fireball f && f.getPersistentDataContainer().has(Items.key("meteor"))) {
            Entity source = f.getShooter() instanceof Entity en ? en : null;
            f.getWorld().createExplosion(f.getLocation(), 3f, false, false, source);
            f.getWorld().spawnParticle(Particle.LAVA, f.getLocation(), 30, 2, 1, 2);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        mana.remove(e.getPlayer().getUniqueId());
        selected.remove(e.getPlayer().getUniqueId());
    }
}
