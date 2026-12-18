package local.server.survivalplus.skills;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.quests.Quests;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Six skills, each with a three-step perk tree bought with one point per level. */
public final class Skills implements Listener {
    public static final int MAX_LEVEL = 50;

    public enum Skill {
        MINING(Material.IRON_PICKAXE), COMBAT(Material.IRON_SWORD), FARMING(Material.IRON_HOE),
        FISHING(Material.FISHING_ROD), MAGIC(Material.BLAZE_ROD), AGILITY(Material.FEATHER);
        final Material icon;

        Skill(Material icon) {
            this.icon = icon;
        }
    }

    public enum Perk {
        PROSPECTOR(Skill.MINING, 3, null, "+10% chance per rank for double ore drops"),
        VEIN_MINER(Skill.MINING, 1, PROSPECTOR, "Sneak while mining ore to break the whole vein"),
        DEEP_HASTE(Skill.MINING, 1, VEIN_MINER, "Haste I while holding a pickaxe"),
        BRUTE(Skill.COMBAT, 3, null, "+6% melee damage per rank"),
        BERSERK(Skill.COMBAT, 1, BRUTE, "+25% damage while below 35% health"),
        SECOND_WIND(Skill.COMBAT, 1, BERSERK, "Survive a lethal hit once every 10 minutes"),
        GREEN_THUMB(Skill.FARMING, 3, null, "+15% chance per rank for extra crops"),
        FERTILIZER(Skill.FARMING, 1, GREEN_THUMB, "Sneak + right-click crops with a hoe to grow a 5x5 area"),
        GOURMET(Skill.FARMING, 1, FERTILIZER, "Custom meals last twice as long"),
        ANGLER(Skill.FISHING, 3, null, "+4% rare catch chance per rank"),
        TREASURE_HUNTER(Skill.FISHING, 1, ANGLER, "Treasure crates are far more common"),
        DOUBLE_CATCH(Skill.FISHING, 1, TREASURE_HUNTER, "20% chance to catch two at once"),
        MANA_POOL(Skill.MAGIC, 3, null, "+25 maximum mana per rank"),
        CHANNELING(Skill.MAGIC, 1, MANA_POOL, "Mana regenerates 75% faster"),
        ARCHMAGE(Skill.MAGIC, 1, CHANNELING, "Unlocks the Meteor spell"),
        SPRINTER(Skill.AGILITY, 1, null, "Permanent Speed I"),
        FEATHERFALL(Skill.AGILITY, 1, SPRINTER, "Take 60% less fall damage"),
        DOUBLE_JUMP(Skill.AGILITY, 1, FEATHERFALL, "Press jump twice in mid-air to leap again");

        public final Skill skill;
        public final int maxRank;
        public final Perk requires;
        public final String description;

        Perk(Skill skill, int maxRank, Perk requires, String description) {
            this.skill = skill;
            this.maxRank = maxRank;
            this.requires = requires;
            this.description = description;
        }
    }

    private static final Map<UUID, Long> secondWindReady = new HashMap<>();
    private static final Map<UUID, Long> fertilizerReady = new HashMap<>();
    private final Map<UUID, Location> lastPosition = new HashMap<>();
    private final Set<UUID> doubleJumpArmed = new HashSet<>();

    public Skills(SurvivalPlus plugin) {
        plugin.command("skills", (s, args) -> {
            if (s instanceof Player p) {
                open(p);
            }
        });
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickPassives, 40L, 40L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickAgility, 200L, 200L);
    }

    // ---- levels ----

    /** level = floor(sqrt(xp / 25)): level 10 needs 2,500 xp, level 20 needs 10,000. */
    public static int levelFor(long xp) {
        return (int) Math.min(MAX_LEVEL, Math.floor(Math.sqrt(xp / 25.0)));
    }

    public static long xpFor(int level) {
        return 25L * level * level;
    }

    public static int level(Player p, Skill s) {
        return levelFor(Data.of(p).getLong("skills." + s.name()));
    }

    public static int rank(Player p, Perk perk) {
        return Data.of(p).getInt("perks." + perk.name());
    }

    public static void addXp(Player p, Skill s, long amount) {
        if (amount <= 0) {
            return;
        }
        YamlConfiguration y = Data.of(p);
        // Wisdom helmets boost all skill xp.
        amount = Math.round(amount * (1 + 0.1 * local.server.survivalplus.gear.Enchants.wisdom(p)));
        long before = y.getLong("skills." + s.name());
        y.set("skills." + s.name(), before + amount);
        int oldLevel = levelFor(before);
        int newLevel = levelFor(before + amount);
        if (newLevel > oldLevel) {
            p.showTitle(Title.title(Text.c("&6" + Text.pretty(s.name()) + " " + newLevel),
                    Text.c("&eYou earned a skill point! &7/skills"),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(500))));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            Quests.checkAchievements(p);
        }
    }

    public static int pointsLeft(Player p, Skill s) {
        int spent = 0;
        for (Perk perk : Perk.values()) {
            if (perk.skill == s) {
                spent += rank(p, perk);
            }
        }
        return level(p, s) - spent;
    }

    // ---- GUI ----

    private void open(Player p) {
        Menu menu = new Menu(6, "Skills & Perks");
        int row = 0;
        for (Skill s : Skill.values()) {
            long xp = Data.of(p).getLong("skills." + s.name());
            int lvl = levelFor(xp);
            String next = lvl >= MAX_LEVEL ? "MAX" : (xp + "/" + xpFor(lvl + 1));
            menu.set(row * 9, Items.icon(s.icon, "&6" + Text.pretty(s.name()) + " &e" + lvl,
                    "&7XP: &f" + next, "&7Unspent points: &a" + pointsLeft(p, s)), null);
            int col = 2;
            for (Perk perk : Perk.values()) {
                if (perk.skill != s) {
                    continue;
                }
                int r = rank(p, perk);
                boolean locked = perk.requires != null && rank(p, perk.requires) == 0;
                Material mat = r >= perk.maxRank ? Material.LIME_STAINED_GLASS_PANE
                        : locked ? Material.GRAY_STAINED_GLASS_PANE : Material.YELLOW_STAINED_GLASS_PANE;
                menu.set(row * 9 + col, Items.icon(mat, (r > 0 ? "&a" : "&e") + Text.pretty(perk.name()) + " &7" + r + "/" + perk.maxRank,
                        "&f" + perk.description,
                        locked ? "&cRequires " + Text.pretty(perk.requires.name()) : r >= perk.maxRank ? "&aMaxed" : "&eClick to spend 1 point"),
                        viewer -> buy(viewer, perk));
                col += 2;
            }
            row++;
        }
        menu.open(p);
    }

    private void buy(Player p, Perk perk) {
        int r = rank(p, perk);
        if (r >= perk.maxRank || (perk.requires != null && rank(p, perk.requires) == 0) || pointsLeft(p, perk.skill) <= 0) {
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        } else {
            Data.of(p).set("perks." + perk.name(), r + 1);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.6f);
        }
        open(p);
    }

    // ---- xp sources and perks ----

    private static int oreXp(Material m) {
        return switch (m) {
            case COAL_ORE, DEEPSLATE_COAL_ORE, COPPER_ORE, DEEPSLATE_COPPER_ORE, NETHER_QUARTZ_ORE -> 2;
            case IRON_ORE, DEEPSLATE_IRON_ORE, REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE, NETHER_GOLD_ORE -> 4;
            case LAPIS_ORE, DEEPSLATE_LAPIS_ORE, GOLD_ORE, DEEPSLATE_GOLD_ORE -> 7;
            case DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE -> 20;
            case EMERALD_ORE, DEEPSLATE_EMERALD_ORE -> 25;
            case ANCIENT_DEBRIS -> 40;
            default -> 0;
        };
    }

    public static boolean isOre(Material m) {
        return oreXp(m) > 0;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        Material type = b.getType();
        if (isOre(type)) {
            addXp(p, Skill.MINING, oreXp(type));
            ItemStack tool = p.getInventory().getItemInMainHand();
            if (p.isSneaking() && rank(p, Perk.VEIN_MINER) > 0 && Tag.ITEMS_PICKAXES.isTagged(tool.getType())) {
                veinMine(p, b, type, tool);
            }
        } else if (Tag.BASE_STONE_OVERWORLD.isTagged(type) && ThreadLocalRandom.current().nextInt(5) == 0) {
            addXp(p, Skill.MINING, 1);
        } else if (b.getBlockData() instanceof Ageable crop && crop.getAge() == crop.getMaximumAge()
                && !Tag.LOGS.isTagged(type)) {
            addXp(p, Skill.FARMING, 3);
            Quests.progress(p, "harvest", 1);
        }
    }

    private void veinMine(Player p, Block start, Material type, ItemStack tool) {
        ArrayDeque<Block> queue = new ArrayDeque<>();
        Set<Block> seen = new HashSet<>();
        queue.add(start);
        seen.add(start);
        int broken = 0;
        while (!queue.isEmpty() && broken < 24) {
            Block b = queue.poll();
            for (BlockFace f : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block n = b.getRelative(f);
                if (n.getType() == type && seen.add(n)) {
                    queue.add(n);
                    n.breakNaturally(tool);
                    addXp(p, Skill.MINING, oreXp(type) / 2);
                    broken++;
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        Material type = e.getBlockState().getType();
        int chance = 0;
        if (isOre(type)) {
            chance = rank(p, Perk.PROSPECTOR) * 10;
        } else if (e.getBlockState().getBlockData() instanceof Ageable) {
            chance = rank(p, Perk.GREEN_THUMB) * 15;
        }
        if (chance > 0 && ThreadLocalRandom.current().nextInt(100) < chance) {
            for (Item drop : e.getItems().toArray(Item[]::new)) {
                ItemStack extra = drop.getItemStack().clone();
                drop.getWorld().dropItemNaturally(drop.getLocation(), extra);
            }
            p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, e.getBlock().getLocation().add(0.5, 0.5, 0.5), 8, 0.3, 0.3, 0.3);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer != null && e.getEntity() instanceof Enemy) {
            double hp = e.getEntity().getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
            addXp(killer, Skill.COMBAT, Math.max(2, Math.round(hp / 2)));
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onMelee(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            double mult = 1 + 0.06 * rank(p, Perk.BRUTE);
            if (rank(p, Perk.BERSERK) > 0 && p.getHealth() < p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue() * 0.35) {
                mult += 0.25;
            }
            e.setDamage(e.getDamage() * mult);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onHurt(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) {
            return;
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && rank(p, Perk.FEATHERFALL) > 0) {
            e.setDamage(e.getDamage() * 0.4);
        }
        if (p.getHealth() - e.getFinalDamage() <= 0 && rank(p, Perk.SECOND_WIND) > 0
                && secondWindReady.getOrDefault(p.getUniqueId(), 0L) <= System.currentTimeMillis()) {
            e.setCancelled(true);
            p.setHealth(Math.min(8, p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue()));
            p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
            p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 1.5, 0), 10, 0.5, 0.5, 0.5);
            p.playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
            Text.send(p, "&6Second Wind! &7(ready again in 10 minutes)");
            secondWindReady.put(p.getUniqueId(), System.currentTimeMillis() + 600_000);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFertilize(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || !p.isSneaking()
                || rank(p, Perk.FERTILIZER) == 0 || !Tag.ITEMS_HOES.isTagged(p.getInventory().getItemInMainHand().getType())
                || !(e.getClickedBlock().getBlockData() instanceof Ageable)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (fertilizerReady.getOrDefault(p.getUniqueId(), 0L) > now) {
            Text.send(p, "&7Fertilizer is recharging.");
            return;
        }
        fertilizerReady.put(p.getUniqueId(), now + 30_000);
        Block c = e.getClickedBlock();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Block b = c.getRelative(dx, 0, dz);
                if (b.getBlockData() instanceof Ageable) {
                    b.applyBoneMeal(BlockFace.UP);
                }
            }
        }
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, c.getLocation().add(0.5, 1, 0.5), 30, 2, 0.5, 2);
    }

    // ---- passives ----

    private void tickPassives() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (rank(p, Perk.SPRINTER) > 0) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 0, true, false));
            }
            if (rank(p, Perk.DEEP_HASTE) > 0 && Tag.ITEMS_PICKAXES.isTagged(p.getInventory().getItemInMainHand().getType())) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 60, 0, true, false));
            }
            if (rank(p, Perk.DOUBLE_JUMP) > 0 && survivalLike(p) && ((LivingEntity) p).isOnGround()) {
                p.setAllowFlight(true);
                doubleJumpArmed.add(p.getUniqueId());
            }
        }
    }

    private void tickAgility() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location now = p.getLocation();
            Location before = lastPosition.put(p.getUniqueId(), now);
            if (before != null && before.getWorld() == now.getWorld() && !p.isFlying() && p.getVehicle() == null) {
                double moved = Math.min(before.distance(now), 80);
                addXp(p, Skill.AGILITY, Math.round(moved / 8));
            }
        }
    }

    private static boolean survivalLike(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    @EventHandler
    public void onDoubleJump(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (!survivalLike(p) || !doubleJumpArmed.remove(p.getUniqueId())) {
            return;
        }
        e.setCancelled(true);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.setVelocity(p.getLocation().getDirection().multiply(0.6).setY(0.75));
        p.setFallDistance(0);
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 12, 0.3, 0.1, 0.3, 0.02);
        p.playSound(p.getLocation(), Sound.ENTITY_BAT_TAKEOFF, 0.6f, 1.2f);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        lastPosition.remove(id);
        if (doubleJumpArmed.remove(id) && survivalLike(e.getPlayer())) {
            e.getPlayer().setAllowFlight(false);
        }
    }
}
