package local.server.survivalplus.boss;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.anim.Rig;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.econ.Economy;
import local.server.survivalplus.gear.Enchants;
import local.server.survivalplus.quests.Quests;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Spider;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.WitherSkull;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Function;

/** Seven realm bosses and one overworld raid boss, each with phases, telegraphed attacks and loot. */
public final class Bosses implements Listener {
    enum Ability { SLAM, SUMMON, VOLLEY, FROST_BREATH, CHAIN_LIGHTNING, GUST, METEOR_RAIN, FIRE_RING, TELEPORT_STRIKE, VOID_PULL, CURSE, CHARGE, SANDSTORM }

    record Def(String id, String name, String realm, Class<? extends Mob> type, double hp, double damage,
               BossBar.Color color, List<List<Ability>> phases, Class<? extends Mob> minion, String legendary,
               Consumer<Mob> gear, Function<Mob, Rig> rig) {
    }

    static final class Fight {
        final Def def;
        final Mob mob;
        final BossBar bar;
        final Rig rig;
        final Set<UUID> damagers = new HashSet<>();
        int phase;
        int cooldown = 5;
        final Set<UUID> minions = new HashSet<>();

        Fight(Def def, Mob mob, BossBar bar, Rig rig) {
            this.def = def;
            this.mob = mob;
            this.bar = bar;
            this.rig = rig;
        }
    }

    private static final Map<String, Def> DEFS = new HashMap<>();
    private final Map<UUID, Fight> fights = new HashMap<>();
    private final Map<UUID, Raid> raids = new HashMap<>();
    public static final org.bukkit.NamespacedKey BOSS = Items.key("boss");

    public Bosses(SurvivalPlus plugin) {
        def(new Def("grove_warden", "&2Grove Warden", "enchanted_forest", IronGolem.class, 320, 9, BossBar.Color.GREEN,
                List.of(List.of(Ability.SLAM, Ability.VOLLEY), List.of(Ability.SLAM, Ability.SUMMON, Ability.VOLLEY),
                        List.of(Ability.SLAM, Ability.SUMMON, Ability.CHARGE)), Spider.class, "verdant_edge", m -> { }, Rigs::treant));
        def(new Def("frost_monarch", "&bFrost Monarch", "frozen_wilds", Skeleton.class, 360, 8, BossBar.Color.BLUE,
                List.of(List.of(Ability.FROST_BREATH, Ability.VOLLEY), List.of(Ability.FROST_BREATH, Ability.SUMMON),
                        List.of(Ability.FROST_BREATH, Ability.SUMMON, Ability.GUST)), Skeleton.class, "frostfang",
                m -> armor(m, Color.fromRGB(0x9ad7ff), Material.DIAMOND_SWORD), Rigs::iceCrown));
        def(new Def("sand_pharaoh", "&6Sand Pharaoh", "desert_ruins", Zombie.class, 400, 10, BossBar.Color.YELLOW,
                List.of(List.of(Ability.SANDSTORM, Ability.SUMMON), List.of(Ability.SANDSTORM, Ability.CURSE, Ability.SUMMON),
                        List.of(Ability.SANDSTORM, Ability.CURSE, Ability.CHARGE)), Zombie.class, "sunscar_bow",
                m -> armor(m, Color.fromRGB(0xe8c96a), Material.GOLDEN_SWORD), null));
        def(new Def("tempest_seraph", "&fTempest Seraph", "skylands", Blaze.class, 360, 8, BossBar.Color.WHITE,
                List.of(List.of(Ability.CHAIN_LIGHTNING, Ability.GUST), List.of(Ability.CHAIN_LIGHTNING, Ability.VOLLEY, Ability.GUST),
                        List.of(Ability.CHAIN_LIGHTNING, Ability.SUMMON, Ability.GUST)), Blaze.class, "galewalker_boots", m -> { }, Rigs::seraph));
        def(new Def("inferno_titan", "&cInferno Titan", "volcanic_wastes", MagmaCube.class, 480, 10, BossBar.Color.RED,
                List.of(List.of(Ability.FIRE_RING, Ability.SLAM), List.of(Ability.FIRE_RING, Ability.METEOR_RAIN, Ability.SUMMON),
                        List.of(Ability.METEOR_RAIN, Ability.FIRE_RING, Ability.SLAM)), Blaze.class, "magmaheart_plate",
                m -> ((MagmaCube) m).setSize(6), Rigs::lavaCrown));
        def(new Def("deep_king", "&eThe Deep King", "underground_kingdom", WitherSkeleton.class, 520, 12, BossBar.Color.YELLOW,
                List.of(List.of(Ability.SLAM, Ability.CHARGE), List.of(Ability.SLAM, Ability.SUMMON, Ability.CHARGE),
                        List.of(Ability.SLAM, Ability.SUMMON, Ability.CHARGE, Ability.CURSE)), Zombie.class, "kingsguard_helm",
                m -> {
                    EntityEquipment eq = m.getEquipment();
                    eq.setHelmet(new ItemStack(Material.GOLDEN_HELMET));
                    eq.setChestplate(new ItemStack(Material.GOLDEN_CHESTPLATE));
                    eq.setItemInMainHand(new ItemStack(Material.GOLDEN_AXE));
                }, Rigs::crown));
        def(new Def("void_sovereign", "&5Void Sovereign", "corrupted_realm", Enderman.class, 800, 14, BossBar.Color.PURPLE,
                List.of(List.of(Ability.TELEPORT_STRIKE, Ability.CURSE), List.of(Ability.TELEPORT_STRIKE, Ability.VOID_PULL, Ability.SUMMON),
                        List.of(Ability.TELEPORT_STRIKE, Ability.VOID_PULL, Ability.METEOR_RAIN, Ability.SUMMON)), org.bukkit.entity.Endermite.class,
                "void_reaver", m -> { }, Rigs::voidHalo));
        def(new Def("warlord_grakk", "&4Warlord Grakk", null, Zombie.class, 450, 11, BossBar.Color.RED,
                List.of(List.of(Ability.SLAM, Ability.CHARGE), List.of(Ability.SLAM, Ability.SUMMON, Ability.CHARGE),
                        List.of(Ability.SLAM, Ability.SUMMON, Ability.CHARGE, Ability.VOLLEY)), Skeleton.class, "warlord_cleaver",
                m -> {
                    EntityEquipment eq = m.getEquipment();
                    eq.setHelmet(new ItemStack(Material.IRON_HELMET));
                    eq.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
                    eq.setLeggings(new ItemStack(Material.IRON_LEGGINGS));
                    eq.setItemInMainHand(new ItemStack(Material.IRON_AXE));
                }, null));

        Items.register("essence_shard", Material.PRISMARINE_SHARD, "&3Essence Shard", 15, true,
                "&7Dropped by elite and realm monsters.", "&7Used to craft boss sigils.");
        for (String realm : List.of("enchanted_forest", "frozen_wilds", "desert_ruins", "skylands", "volcanic_wastes", "underground_kingdom", "corrupted_realm")) {
            Items.register("essence_" + realm, Material.GLOWSTONE_DUST, "&d" + Text.pretty(realm.toUpperCase()) + " Essence", 80, true,
                    "&7Dropped by the realm's guardian.", "&7Crafts the next realm key and legendary gear.");
        }
        DEFS.values().forEach(d -> {
            if (d.realm != null) {
                Items.register("sigil_" + d.id, Material.NETHER_STAR, "&5Sigil: " + d.name, 0, false,
                        "&7Right-click the ground in the", "&7" + Text.pretty(d.realm.toUpperCase()) + " to summon its guardian.");
            }
        });
        Items.register("war_horn", Material.BONE, "&4War Horn", 0, true,
                "&7Right-click in the overworld to start", "&7a raid: three waves, then Warlord Grakk.");

        plugin.command("spboss", (s, args) -> {
            if (s instanceof Player p && args.length == 1 && DEFS.containsKey(args[0])) {
                spawn(DEFS.get(args[0]), p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(6)));
            } else {
                Text.send(s, "&cUsage: /spboss <" + String.join("|", DEFS.keySet()) + ">");
            }
        });
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickRigs, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickFights, 20L, 20L);
        for (World w : Bukkit.getWorlds()) {
            w.getEntities().stream().filter(e -> e.getPersistentDataContainer().has(BOSS) || e.getPersistentDataContainer().has(Items.key("rig")))
                    .forEach(Entity::remove);
        }
    }

    private static void def(Def d) {
        DEFS.put(d.id, d);
    }

    private static void armor(Mob m, Color color, Material weapon) {
        EntityEquipment eq = m.getEquipment();
        for (Material mat : new Material[]{Material.LEATHER_HELMET, Material.LEATHER_CHESTPLATE, Material.LEATHER_LEGGINGS, Material.LEATHER_BOOTS}) {
            ItemStack piece = new ItemStack(mat);
            piece.editMeta(LeatherArmorMeta.class, lm -> lm.setColor(color));
            switch (mat) {
                case LEATHER_HELMET -> eq.setHelmet(piece);
                case LEATHER_CHESTPLATE -> eq.setChestplate(piece);
                case LEATHER_LEGGINGS -> eq.setLeggings(piece);
                default -> eq.setBoots(piece);
            }
        }
        eq.setItemInMainHand(new ItemStack(weapon));
    }

    public static boolean isBoss(Entity e) {
        return e.getPersistentDataContainer().has(BOSS);
    }

    // ---- spawning ----

    Fight spawn(Def def, Location at) {
        Mob mob = at.getWorld().spawn(at, def.type, m -> {
            m.getPersistentDataContainer().set(BOSS, PersistentDataType.STRING, def.id);
            def.gear.accept(m); // first: MagmaCube.setSize resets health
            m.customName(Text.c(def.name));
            m.setCustomNameVisible(true);
            m.setRemoveWhenFarAway(false);
            m.setPersistent(false);
            m.getAttribute(Attribute.MAX_HEALTH).setBaseValue(def.hp);
            m.setHealth(def.hp);
            if (m.getAttribute(Attribute.ATTACK_DAMAGE) != null) {
                m.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(def.damage);
            }
            if (m.getAttribute(Attribute.KNOCKBACK_RESISTANCE) != null) {
                m.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(0.8);
            }
            m.getAttribute(Attribute.FOLLOW_RANGE).setBaseValue(40);
            if (m.getEquipment() != null) {
                for (EquipmentSlot slot : EquipmentSlot.values()) {
                    try {
                        m.getEquipment().setDropChance(slot, 0f);
                    } catch (IllegalArgumentException ignored) {
                        // body/saddle slots don't exist on every mob
                    }
                }
            }
        });
        BossBar bar = BossBar.bossBar(Text.c(def.name), 1f, def.color, BossBar.Overlay.NOTCHED_10);
        Rig rig = def.rig == null ? null : def.rig.apply(mob);
        if (rig != null) {
            rig.spawn();
        }
        Fight f = new Fight(def, mob, bar, rig);
        fights.put(mob.getUniqueId(), f);
        mob.getWorld().playSound(at, Sound.ENTITY_WITHER_SPAWN, 1.5f, 0.8f);
        for (Player p : near(mob, 48)) {
            p.showTitle(Title.title(Text.c(def.name), Text.c("&7has awakened!"),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(600))));
        }
        return f;
    }

    static List<Player> near(Entity e, double r) {
        List<Player> out = new ArrayList<>();
        for (Player p : e.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(e.getLocation()) <= r * r && !p.isDead()) {
                out.add(p);
            }
        }
        return out;
    }

    @EventHandler
    public void onSummon(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        String id = Items.id(e.getItem());
        if (id == null) {
            return;
        }
        Player p = e.getPlayer();
        Location at = e.getClickedBlock().getLocation().add(0.5, 1, 0.5);
        if (id.startsWith("sigil_")) {
            e.setCancelled(true);
            Def def = DEFS.get(id.substring(6));
            if (!p.getWorld().getName().equals("realm_" + def.realm)) {
                Text.send(p, "&cThis sigil only works in the " + Text.pretty(def.realm.toUpperCase()) + ".");
                return;
            }
            if (fights.values().stream().anyMatch(f -> f.mob.getWorld() == p.getWorld())) {
                Text.send(p, "&cA guardian is already awake in this realm.");
                return;
            }
            e.getItem().setAmount(e.getItem().getAmount() - 1);
            spawn(def, at);
        } else if (id.equals("war_horn")) {
            e.setCancelled(true);
            if (p.getWorld().getEnvironment() != World.Environment.NORMAL || p.getWorld().getName().startsWith("realm_")) {
                Text.send(p, "&cRaids can only be called in the overworld.");
                return;
            }
            if (!raids.isEmpty()) {
                Text.send(p, "&cA raid is already underway.");
                return;
            }
            e.getItem().setAmount(e.getItem().getAmount() - 1);
            Raid raid = new Raid(at);
            raids.put(p.getUniqueId(), raid);
            raid.nextWave();
        }
    }

    // ---- fight loop ----

    private void tickRigs() {
        for (Fight f : fights.values()) {
            if (f.rig == null) {
                continue;
            }
            if (!f.rig.busy()) {
                boolean awake = !near(f.mob, 24).isEmpty();
                f.rig.play(!awake ? "sleep" : f.rig.moving() ? "walk" : "idle");
            }
            f.rig.tick();
        }
    }

    private void tickFights() {
        for (Fight f : new ArrayList<>(fights.values())) {
            if (!f.mob.isValid()) {
                end(f);
                continue;
            }
            double max = f.mob.getAttribute(Attribute.MAX_HEALTH).getValue();
            float progress = (float) Math.max(0, Math.min(1, f.mob.getHealth() / max));
            f.bar.progress(progress);
            List<Player> players = near(f.mob, 40);
            for (Player p : f.mob.getWorld().getPlayers()) {
                if (players.contains(p)) {
                    p.showBossBar(f.bar);
                } else {
                    p.hideBossBar(f.bar);
                }
            }
            int phase = progress > 0.66 ? 0 : progress > 0.33 ? 1 : 2;
            if (phase > f.phase) {
                f.phase = phase;
                f.mob.getWorld().playSound(f.mob.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 1.5f, 0.9f);
                players.forEach(p -> Text.send(p, f.def.name + " &7enters phase " + (phase + 1) + "!"));
                f.mob.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 600, phase - 1));
            }
            if (players.isEmpty() || --f.cooldown > 0) {
                continue;
            }
            List<Ability> pool = f.def.phases.get(f.phase);
            Ability a = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
            f.cooldown = 6 - f.phase;
            telegraph(f, a, players);
        }
        raids.values().removeIf(Raid::tick);
    }

    private void telegraph(Fight f, Ability a, List<Player> players) {
        players.forEach(p -> p.sendActionBar(Text.c(f.def.name + " &7prepares &f" + Text.pretty(a.name()) + "&7!")));
        f.mob.getWorld().spawnParticle(Particle.WITCH, f.mob.getLocation().add(0, 1.5, 0), 40, 0.8, 0.8, 0.8);
        f.mob.getWorld().playSound(f.mob.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.5f, 0.5f);
        if (f.rig != null) {
            f.rig.play("attack");
        }
        Bukkit.getScheduler().runTaskLater(SurvivalPlus.get(), () -> {
            if (f.mob.isValid()) {
                execute(f, a, near(f.mob, 40));
            }
        }, 25L);
    }

    private void execute(Fight f, Ability a, List<Player> players) {
        Mob m = f.mob;
        World w = m.getWorld();
        Location c = m.getLocation();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (a) {
            case SLAM -> {
                for (Player p : near(m, 7)) {
                    p.damage(f.def.damage * 0.8, m);
                    p.setVelocity(p.getLocation().toVector().subtract(c.toVector()).normalize().multiply(1.2).setY(0.7));
                }
                ring(w, c, 7, Particle.EXPLOSION, 16);
                w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.6f);
            }
            case SUMMON -> {
                int count = Math.min(6, 2 + players.size());
                for (int i = 0; i < count; i++) {
                    Location at = c.clone().add(r.nextDouble(-5, 5), 0, r.nextDouble(-5, 5));
                    at.setY(w.getHighestBlockYAt(at) + 1);
                    Mob minion = w.spawn(at, f.def.minion, mm -> {
                        mm.customName(Text.c("&7Servant of " + Text.plain(Text.c(f.def.name))));
                        mm.setPersistent(false);
                    });
                    if (!players.isEmpty()) {
                        minion.setTarget(players.get(r.nextInt(players.size())));
                    }
                    f.minions.add(minion.getUniqueId());
                }
                w.spawnParticle(Particle.LARGE_SMOKE, c, 40, 3, 1, 3, 0.02);
            }
            case VOLLEY -> {
                for (Player p : players) {
                    Vector dir = p.getEyeLocation().toVector().subtract(m.getEyeLocation().toVector()).normalize();
                    for (int i = 0; i < 3; i++) {
                        Arrow arrow = m.launchProjectile(Arrow.class, dir.clone().add(new Vector(r.nextDouble(-0.08, 0.08), r.nextDouble(0, 0.1), r.nextDouble(-0.08, 0.08))).multiply(1.8));
                        arrow.setDamage(f.def.damage * 0.4);
                        arrow.setPickupStatus(org.bukkit.entity.AbstractArrow.PickupStatus.DISALLOWED);
                    }
                }
            }
            case FROST_BREATH -> {
                Vector fwd = c.getDirection().setY(0).normalize();
                for (Player p : near(m, 9)) {
                    Vector to = p.getLocation().toVector().subtract(c.toVector()).setY(0).normalize();
                    if (fwd.dot(to) > 0.4) {
                        p.damage(f.def.damage * 0.6, m);
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 2));
                        p.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 80, 1));
                    }
                }
                for (int d = 1; d <= 9; d++) {
                    w.spawnParticle(Particle.ITEM_SNOWBALL, c.clone().add(fwd.clone().multiply(d)).add(0, 1.3, 0), 10, 0.25 * d, 0.3, 0.25 * d);
                }
                w.playSound(c, Sound.BLOCK_GLASS_BREAK, 1.5f, 0.5f);
            }
            case CHAIN_LIGHTNING -> players.stream().limit(4).forEach(p -> {
                w.strikeLightningEffect(p.getLocation());
                p.damage(f.def.damage * 0.7, m);
            });
            case GUST -> {
                for (Player p : near(m, 12)) {
                    p.setVelocity(p.getLocation().toVector().subtract(c.toVector()).normalize().multiply(1.8).setY(0.6));
                }
                ring(w, c, 6, Particle.CLOUD, 24);
                w.playSound(c, Sound.ENTITY_ENDER_DRAGON_FLAP, 1.5f, 0.7f);
            }
            case METEOR_RAIN -> {
                for (Player p : players) {
                    Location target = p.getLocation();
                    w.spawnParticle(Particle.LAVA, target, 10, 1, 0.1, 1);
                    Bukkit.getScheduler().runTaskLater(SurvivalPlus.get(), () -> {
                        w.createExplosion(target, 2.2f, false, false, m);
                        w.spawnParticle(Particle.FLAME, target, 40, 1.5, 0.5, 1.5, 0.05);
                    }, 20L);
                }
            }
            case FIRE_RING -> {
                for (Player p : near(m, 8)) {
                    p.setFireTicks(100);
                    p.damage(f.def.damage * 0.5, m);
                }
                ring(w, c, 8, Particle.FLAME, 40);
                w.playSound(c, Sound.ENTITY_BLAZE_SHOOT, 1.5f, 0.6f);
            }
            case TELEPORT_STRIKE -> {
                if (!players.isEmpty()) {
                    Player p = players.get(r.nextInt(players.size()));
                    Location behind = p.getLocation().subtract(p.getLocation().getDirection().setY(0).normalize().multiply(2));
                    w.spawnParticle(Particle.PORTAL, c, 60, 0.5, 1, 0.5);
                    m.teleport(behind);
                    p.damage(f.def.damage, m);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0));
                }
            }
            case VOID_PULL -> {
                for (Player p : near(m, 16)) {
                    p.setVelocity(c.toVector().subtract(p.getLocation().toVector()).normalize().multiply(1.4).setY(0.3));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1));
                }
                ring(w, c, 10, Particle.PORTAL, 60);
                for (int i = 0; i < 3 && !players.isEmpty(); i++) {
                    Player p = players.get(r.nextInt(players.size()));
                    WitherSkull skull = m.launchProjectile(WitherSkull.class, p.getEyeLocation().toVector().subtract(m.getEyeLocation().toVector()).normalize());
                    skull.setCharged(false);
                }
            }
            case CURSE -> players.forEach(p -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 80, 0));
                p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 120, 0));
                w.spawnParticle(Particle.WITCH, p.getLocation().add(0, 1, 0), 20, 0.4, 0.6, 0.4);
            });
            case CHARGE -> {
                if (!players.isEmpty()) {
                    Player p = players.get(r.nextInt(players.size()));
                    Vector dir = p.getLocation().toVector().subtract(c.toVector()).setY(0).normalize();
                    m.setVelocity(dir.multiply(2.2).setY(0.3));
                    w.playSound(c, Sound.ENTITY_RAVAGER_ROAR, 1.2f, 1f);
                    Bukkit.getScheduler().runTaskLater(SurvivalPlus.get(), () -> near(m, 3).forEach(t -> {
                        t.damage(f.def.damage, m);
                        t.setVelocity(dir.clone().multiply(1.5).setY(0.5));
                    }), 10L);
                }
            }
            case SANDSTORM -> {
                for (Player p : near(m, 14)) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 0));
                    p.damage(f.def.damage * 0.4, m);
                }
                w.spawnParticle(Particle.CLOUD, c.clone().add(0, 2, 0), 150, 8, 2, 8, 0.1);
            }
        }
    }

    private static void ring(World w, Location c, double radius, Particle particle, int points) {
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            w.spawnParticle(particle, c.clone().add(Math.cos(a) * radius, 0.4, Math.sin(a) * radius), 1, 0, 0, 0, 0);
        }
    }

    // ---- damage, death, cleanup ----

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        Fight f = fights.get(e.getEntity().getUniqueId());
        if (f == null) {
            return;
        }
        Entity src = e.getDamager() instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Entity sh ? sh : e.getDamager();
        if (src instanceof Player p) {
            f.damagers.add(p.getUniqueId());
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        Fight f = fights.get(e.getEntity().getUniqueId());
        if (f == null) {
            return;
        }
        e.getDrops().clear();
        e.setDroppedExp(500);
        Location at = e.getEntity().getLocation();
        World w = at.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (f.def.realm != null) {
            w.dropItemNaturally(at, Items.make("essence_" + f.def.realm, r.nextInt(2, 4)));
        }
        w.dropItemNaturally(at, Items.make("essence_shard", r.nextInt(2, 5)));
        w.dropItemNaturally(at, Enchants.randomRune());
        if (r.nextInt(100) < 25) {
            w.dropItemNaturally(at, Items.make(f.def.legendary));
        }
        if (f.def.id.equals("void_sovereign")) {
            w.dropItemNaturally(at, Items.make("spectral_whistle"));
        }
        for (UUID id : f.damagers) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            Economy.give(p, 300);
            Data.add(p, "bosses." + f.def.id, 1);
            Quests.unlock(p, "FIRST_BOSS");
            if (f.def.id.equals("warlord_grakk")) {
                Quests.unlock(p, "RAID_LEADER");
            }
            Quests.progress(p, "boss", 1);
            Text.send(p, "&6" + Text.plain(Text.c(f.def.name)) + " has fallen! &e+300 coins");
        }
        w.playSound(at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, 1f);
        end(f);
    }

    private void end(Fight f) {
        fights.remove(f.mob.getUniqueId());
        if (f.rig != null) {
            f.rig.remove();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.hideBossBar(f.bar);
        }
        for (UUID id : f.minions) {
            Entity minion = Bukkit.getEntity(id);
            if (minion != null) {
                minion.remove();
            }
        }
    }

    @EventHandler
    public void onBurn(EntityCombustEvent e) {
        if (isBoss(e.getEntity())) {
            e.setCancelled(true); // undead bosses must not burn in daylight
        }
    }

    @EventHandler
    public void onTeleport(EntityTeleportEvent e) {
        if (e.getEntity() instanceof Enderman && isBoss(e.getEntity())) {
            e.setCancelled(true); // the Void Sovereign only blinks through its own ability
        }
    }

    public void shutdown() {
        new ArrayList<>(fights.values()).forEach(f -> {
            end(f);
            f.mob.remove();
        });
        raids.values().forEach(Raid::cleanup);
    }

    // ---- raids ----

    final class Raid {
        final Location center;
        int wave;
        final Set<UUID> alive = new HashSet<>();
        int ticksLeft = 600;
        Fight boss;

        Raid(Location center) {
            this.center = center;
        }

        void nextWave() {
            wave++;
            World w = center.getWorld();
            List<Player> players = nearLoc(center, 60);
            players.forEach(p -> p.showTitle(Title.title(Text.c("&4Raid: Wave " + wave), Text.c("&7Defend the horn!"),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(400)))));
            w.playSound(center, Sound.EVENT_RAID_HORN, 3f, 1f);
            int count = 4 + 2 * wave + players.size() * 2;
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int i = 0; i < count; i++) {
                double a = r.nextDouble(Math.PI * 2);
                Location at = center.clone().add(Math.cos(a) * r.nextDouble(12, 20), 0, Math.sin(a) * r.nextDouble(12, 20));
                at.setY(w.getHighestBlockYAt(at) + 1);
                Class<? extends Mob> type = switch (r.nextInt(3)) {
                    case 0 -> Zombie.class;
                    case 1 -> Skeleton.class;
                    default -> Spider.class;
                };
                Mob mob = w.spawn(at, type, m -> {
                    m.customName(Text.c("&cRaider"));
                    m.setPersistent(false);
                    m.getPersistentDataContainer().set(Items.key("raider"), PersistentDataType.BYTE, (byte) 1);
                    if (m.getEquipment() != null && !(m instanceof Spider)) {
                        m.getEquipment().setHelmet(new ItemStack(Material.IRON_HELMET));
                        m.getEquipment().setHelmetDropChance(0f);
                    }
                });
                if (!players.isEmpty()) {
                    mob.setTarget(players.get(r.nextInt(players.size())));
                }
                alive.add(mob.getUniqueId());
            }
        }

        /** Returns true when the raid is over. */
        boolean tick() {
            if (--ticksLeft <= 0) {
                nearLoc(center, 80).forEach(p -> Text.send(p, "&7The raid has dispersed."));
                cleanup();
                return true;
            }
            if (boss != null) {
                return !boss.mob.isValid();
            }
            alive.removeIf(id -> {
                Entity en = Bukkit.getEntity(id);
                return en == null || en.isDead();
            });
            if (alive.isEmpty()) {
                if (wave < 3) {
                    nextWave();
                } else {
                    boss = spawn(DEFS.get("warlord_grakk"), center);
                }
            }
            return false;
        }

        void cleanup() {
            for (UUID id : alive) {
                Entity en = Bukkit.getEntity(id);
                if (en != null) {
                    en.remove();
                }
            }
        }
    }

    static List<Player> nearLoc(Location c, double r) {
        List<Player> out = new ArrayList<>();
        for (Player p : c.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(c) <= r * r) {
                out.add(p);
            }
        }
        return out;
    }
}
