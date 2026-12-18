package local.server.survivalplus.npc;

import de.eisi05.npc.api.ai.Goal;
import de.eisi05.npc.api.ai.goals.AttackEntityGoal;
import de.eisi05.npc.api.ai.goals.FollowEntityGoal;
import de.eisi05.npc.api.events.NpcDamageEvent;
import de.eisi05.npc.api.events.NpcDeathEvent;
import de.eisi05.npc.api.objects.NPC;
import de.eisi05.npc.api.objects.NpcName;
import de.eisi05.npc.api.objects.NpcOption;
import de.eisi05.npc.api.utils.RegistryPredicate;
import de.eisi05.npc.api.utils.SerializableBiPredicate;
import de.eisi05.npc.api.utils.serialize.NpcRegistry;
import local.server.survivalplus.boss.Bosses;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.quests.Quests;
import local.server.survivalplus.travel.Compass;
import local.server.survivalplus.travel.Waystones;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Recruited villagers who follow their player, fight hostile mobs, carry gear and support in battle. */
final class Companions implements Listener {
    static final String TAG = "sp:companion";
    private static final String FILTER = "sp_guard";
    private static final long KNOCKOUT_MS = 5 * 60 * 1000;
    /** Gear slots in the companion menu (top row) and what they hold. */
    private static final EquipmentSlot[] GEAR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.HAND};
    private static final int BAG_START = 9;
    private static final int BAG_SIZE = 18;

    private final Npcs npcs;
    private final Map<UUID, NPC> active = new HashMap<>();
    private final Map<UUID, Long> lastGuardHit = new HashMap<>();

    Companions(Npcs npcs) {
        this.npcs = npcs;
        // Companions target hostile mobs that are within 16 blocks of their owner (the expression).
        NpcRegistry.registerTargetFilterParser(FILTER, ownerId -> {
            UUID owner = UUID.fromString(ownerId);
            return (SerializableBiPredicate<LivingEntity, NPC>) (target, npc) -> {
                Player p = Bukkit.getPlayer(owner);
                return p != null && (target instanceof Enemy || Bosses.isBoss(target)) && !target.isDead() && target.getWorld() == p.getWorld()
                        && target.getLocation().distanceSquared(p.getLocation()) < 256
                        && !target.getPersistentDataContainer().has(Items.key("summoned"));
            };
        });
        npcs.plugin.command("companion", (s, args) -> {
            if (!(s instanceof Player p)) {
                return;
            }
            String id = activeId(p);
            if (id == null) {
                Text.send(p, "&7You have no companion. Befriend a villager (" + Npcs.RECRUIT_AT + "♥) and ask them to join you.");
            } else if (args.length == 1 && args[0].equalsIgnoreCase("dismiss")) {
                dismiss(p, true);
            } else if (args.length == 1 && args[0].equalsIgnoreCase("summon")) {
                summon(p);
            } else if (args.length == 1 && args[0].equalsIgnoreCase("guide")) {
                guide(p);
            } else {
                menu(p, npcs.characters.get(id));
            }
        });
        Bukkit.getScheduler().runTaskTimer(npcs.plugin, this::tick, 40L, 40L);
    }

    private boolean ready;

    /** Called once NpcPlugin's API is up. */
    void ready() {
        ready = true;
        Bukkit.getOnlinePlayers().forEach(this::summon);
    }

    String activeId(Player p) {
        return Data.of(p).getString("companion.id");
    }

    boolean isCompanion(NPC npc) {
        return npc.getTags().contains(TAG);
    }

    boolean near(Player p) {
        NPC npc = active.get(p.getUniqueId());
        return npc != null && npc.getLocation().getWorld() == p.getWorld() && npc.getLocation().distanceSquared(p.getLocation()) < 100;
    }

    private static UUID owner(NPC npc) {
        for (String t : npc.getTags()) {
            if (t.startsWith("sp:owner:")) {
                return UUID.fromString(t.substring(9));
            }
        }
        return null;
    }

    // ---- recruiting and spawning ----

    void recruit(Player p, Character c) {
        if (!c.recruitable()) {
            npcs.say(p, c, "I'm needed here in the village, but I'll cheer for you!");
            return;
        }
        if (Npcs.friendship(p, c.id()) < Npcs.RECRUIT_AT) {
            npcs.say(p, c, "Maybe once we know each other better...");
            return;
        }
        String current = activeId(p);
        if (current != null && !current.equals(c.id())) {
            dismiss(p, false);
            Text.send(p, npcs.characters.get(current).display() + " &7heads back to the village.");
        }
        Data.of(p).set("companion.id", c.id());
        Data.of(p).set("companion.down_until", 0L);
        npcs.say(p, c, "Really? Let's go! I'll watch your back.");
        Quests.unlock(p, "COMPANION");
        summon(p);
    }

    void summon(Player p) {
        String id = activeId(p);
        Character c = id == null ? null : npcs.characters.get(id);
        if (!ready || c == null || active.containsKey(p.getUniqueId())) {
            return;
        }
        long downUntil = Data.of(p).getLong("companion.down_until");
        if (downUntil > System.currentTimeMillis()) {
            Text.send(p, c.display() + " &7is still recovering (" + ((downUntil - System.currentTimeMillis()) / 60000 + 1) + " min).");
            return;
        }
        Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(-1.5));
        NPC npc = new NPC(at, NpcName.of(Text.c(c.display() + " &8(" + p.getName() + ")")));
        npc.addTag(TAG);
        npc.addTag("sp:char:" + c.id());
        npc.addTag("sp:owner:" + p.getUniqueId());
        npc.setOption(NpcOption.LOOK_AT_PLAYER, 4.0);
        npc.setOption(NpcOption.EQUIPMENT, gear(p));
        npcs.applySkin(npc, npcs.skin(c, Data.of(p).getInt("npc." + c.id() + ".outfit")));
        Goal attack = new AttackEntityGoal(new RegistryPredicate<>(FILTER, p.getUniqueId().toString()));
        attack.setPriority(Goal.Priority.HIGH);
        Goal follow = new FollowEntityGoal(p.getUniqueId());
        follow.setPriority(Goal.Priority.MEDIUM);
        npc.addGoal(attack);
        npc.addGoal(follow);
        npc.getCombatManager().setEnabled(true).setMaxHealth(40).setCurrentHealth(40);
        npc.setEnabled(true);
        npc.startGoals();
        npc.showNpcToAllPlayers();
        active.put(p.getUniqueId(), npc);
    }

    void dismiss(Player p, boolean forget) {
        NPC npc = active.remove(p.getUniqueId());
        lastGuardHit.remove(p.getUniqueId());
        if (npc != null) {
            npcs.remove(npc);
        }
        if (forget) {
            Character c = npcs.characters.get(activeId(p));
            if (c != null) {
                Text.send(p, c.display() + " &7waves and heads home. Visit the village to recruit them again.");
            }
            Data.of(p).set("companion.id", null);
        }
    }

    void refreshSkin(String file) {
        for (UUID owner : active.keySet().toArray(UUID[]::new)) {
            Player p = Bukkit.getPlayer(owner);
            Character c = p == null ? null : npcs.characters.get(activeId(p));
            if (c != null && !c.outfits().isEmpty()) {
                int outfit = Data.of(p).getInt("npc." + c.id() + ".outfit");
                if (file.equals(c.outfits().get(Math.floorMod(outfit, c.outfits().size())))) {
                    dismiss(p, false);
                    summon(p);
                }
            }
        }
    }

    void toggleOutfit(Player p, Character c) {
        int next = Data.of(p).getInt("npc." + c.id() + ".outfit") + 1;
        Data.of(p).set("npc." + c.id() + ".outfit", next % Math.max(1, c.outfits().size()));
        npcs.say(p, c, next % 2 == 1 ? "My festival outfit? Okay, I'll wear it when we travel together!" : "Back to my usual clothes!");
        if (c.id().equals(activeId(p))) {
            // A new UUID also invalidates the browser's cached skin for the old NPC.
            dismiss(p, false);
            summon(p);
        }
    }

    // ---- equipment and bag ----

    private Map<EquipmentSlot, ItemStack> gear(Player p) {
        Map<EquipmentSlot, ItemStack> out = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : GEAR) {
            String raw = Data.of(p).getString("companion.gear." + slot.name());
            if (raw != null) {
                out.put(slot, Items.decode(raw));
            }
        }
        return out;
    }

    private static boolean fits(EquipmentSlot slot, ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return true;
        }
        if (slot == EquipmentSlot.HAND) {
            return true;
        }
        return item.getType().getEquipmentSlot() == slot;
    }

    void onClick(Player p, NPC npc, Character c) {
        if (!p.getUniqueId().equals(owner(npc))) {
            Text.send(p, c.display() + " &7is travelling with someone else.");
            return;
        }
        if (p.isSneaking()) {
            menu(p, c);
        } else {
            java.util.List<String> lines = c.companionLines().isEmpty()
                    ? java.util.List.of("Ready when you are!", "I've got your back.") : c.companionLines();
            npcs.say(p, c, lines.get((int) (System.currentTimeMillis() / 1000 % lines.size())) + " &8(sneak + click for gear)");
        }
    }

    void menu(Player p, Character c) {
        Menu menu = new Menu(3, c.name() + "'s Gear");
        Map<EquipmentSlot, ItemStack> gear = gear(p);
        for (int i = 0; i < GEAR.length; i++) {
            menu.getInventory().setItem(i, gear.get(GEAR[i]));
        }
        String[] labels = {"&7Helmet", "&7Chestplate", "&7Leggings", "&7Boots", "&7Weapon (bow = ranged)"};
        for (int i = GEAR.length; i < 9; i++) {
            if (i == 7 && c.id().equals("sora")) {
                menu.set(i, Items.icon(Material.COMPASS, "&eAsk Sora for directions"), who -> {
                    who.closeInventory();
                    guide(who);
                });
                menu.lock(i);
                continue;
            }
            menu.set(i, Items.icon(Material.GRAY_STAINED_GLASS_PANE, i == 8 ? "&cDismiss " + c.name() : "&8Gear: slots 1-5", i == 8 ? "&7Sends them home" : String.join("&8, ", labels)),
                    i == 8 ? who -> {
                        who.closeInventory();
                        dismiss(who, true);
                    } : null);
            menu.lock(i);
        }
        java.util.List<String> bag = Data.of(p).getStringList("companion.bag");
        for (int i = 0; i < bag.size() && i < BAG_SIZE; i++) {
            if (!bag.get(i).isEmpty()) {
                menu.getInventory().setItem(BAG_START + i, Items.decode(bag.get(i)));
            }
        }
        menu.editable(item -> true, inv -> saveMenu(p, inv));
        menu.open(p);
    }

    private void guide(Player p) {
        if (!"sora".equals(activeId(p)) || !near(p)) {
            Text.send(p, "&7Sora needs to be travelling nearby to offer directions.");
            return;
        }
        Waystones.Destination destination = npcs.plugin.waystones().nearestAttuned(p);
        Location target = destination == null ? p.getWorld().getSpawnLocation() : destination.location();
        String name = destination == null ? "this world's spawn" : destination.name();
        double dx = target.getX() - p.getLocation().getX();
        double dz = target.getZ() - p.getLocation().getZ();
        double distance = Math.hypot(dx, dz);
        if (distance < 2) {
            npcs.say(p, npcs.characters.get("sora"), "We're already at " + name + ".");
        } else {
            npcs.say(p, npcs.characters.get("sora"), name + " is "
                    + Math.round(distance) + " blocks " + Compass.direction(dx, dz) + " of us.");
        }
    }

    private void saveMenu(Player p, Inventory inv) {
        for (int i = 0; i < GEAR.length; i++) {
            ItemStack item = inv.getItem(i);
            if (item != null && !fits(GEAR[i], item)) {
                p.getInventory().addItem(item).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
                Text.send(p, "&c" + Text.pretty(item.getType().name()) + " doesn't fit that slot; returned it.");
                item = null;
            }
            Data.of(p).set("companion.gear." + GEAR[i].name(), item == null || item.getType().isAir() ? null : Items.encode(item));
        }
        java.util.List<String> bag = new java.util.ArrayList<>();
        for (int i = 0; i < BAG_SIZE; i++) {
            ItemStack item = inv.getItem(BAG_START + i);
            bag.add(item == null || item.getType().isAir() ? "" : Items.encode(item));
        }
        Data.of(p).set("companion.bag", bag);
        NPC npc = active.get(p.getUniqueId());
        if (npc != null) {
            npc.setOption(NpcOption.EQUIPMENT, gear(p));
            npc.reload();
        }
    }

    // ---- behaviour ----

    private void tick() {
        long now = System.currentTimeMillis();
        if (ready) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (activeId(p) != null && !active.containsKey(p.getUniqueId())
                        && Data.of(p).getLong("companion.down_until") <= now) summon(p);
            }
        }
        for (Map.Entry<UUID, NPC> e : new HashMap<>(active).entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            NPC npc = e.getValue();
            if (p == null) {
                continue;
            }
            Location at = npc.getLocation();
            // Catch up after teleports, world changes or getting stuck.
            if (at.getWorld() != p.getWorld() || at.distanceSquared(p.getLocation()) > 900) {
                dismiss(p, false);
                summon(p);
                continue;
            }
            // Support ability every 10 seconds while monsters are near the owner.
            if (now / 2000 % 5 != 0) {
                continue;
            }
            boolean danger = p.getNearbyEntities(10, 5, 10).stream().anyMatch(en -> en instanceof Enemy || Bosses.isBoss(en));
            if (!danger) {
                continue;
            }
            switch (Data.of(p).getString("companion.id", "")) {
                case "yuki" -> {
                    double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
                    p.setHealth(Math.min(max, p.getHealth() + 4));
                    p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2, 0), 4, 0.3, 0.2, 0.3);
                }
                case "sora" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 120, 0));
                case "akari" -> p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 120, 0));
                case "kaito" -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 120, 0));
                default -> {
                }
            }
        }
    }

    @EventHandler
    public void onHurt(NpcDamageEvent e) {
        if (isCompanion(e.getNpc())) {
            e.setCancelled(true); // players can't hurt companions
        }
    }

    /** Hostile attacks on the owner also wear down a nearby companion. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOwnerHurt(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getFinalDamage() <= 0) return;
        org.bukkit.entity.Entity attacker = e.getDamager();
        if (attacker instanceof Projectile projectile && projectile.getShooter() instanceof org.bukkit.entity.Entity shooter)
            attacker = shooter;
        if (!(attacker instanceof Enemy) && !Bosses.isBoss(attacker)) return;
        NPC npc = active.get(p.getUniqueId());
        if (npc == null || !near(p)) return;
        long now = System.currentTimeMillis();
        if (now - lastGuardHit.getOrDefault(p.getUniqueId(), 0L) < 2000) return;
        lastGuardHit.put(p.getUniqueId(), now);
        double remaining = npc.getCombatManager().getCurrentHealth() - Math.min(8, Math.max(1, e.getFinalDamage()));
        if (remaining > 0) {
            npc.getCombatManager().setCurrentHealth(remaining);
        } else {
            Bukkit.getScheduler().runTask(npcs.plugin, () -> {
                if (active.get(p.getUniqueId()) == npc) knockout(p, npc);
            });
        }
    }

    private void knockout(Player p, NPC npc) {
        Data.of(p).set("companion.down_until", System.currentTimeMillis() + KNOCKOUT_MS);
        Text.send(p, "&c" + Text.plain(npc.getName()) + " &7was knocked out and will rest for 5 minutes.");
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 1f, 1.4f);
        dismiss(p, false);
    }

    @EventHandler
    public void onDown(NpcDeathEvent e) {
        UUID owner = owner(e.getNpc());
        if (!isCompanion(e.getNpc()) || owner == null) {
            return;
        }
        e.setCancelled(true);
        Player p = Bukkit.getPlayer(owner);
        if (p != null) {
            Bukkit.getScheduler().runTask(npcs.plugin, () -> {
                if (active.get(owner) == e.getNpc()) knockout(p, e.getNpc());
            }); // not while NpcPlugin is mid-event
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Bukkit.getScheduler().runTaskLater(npcs.plugin, () -> {
            if (e.getPlayer().isOnline()) {
                summon(e.getPlayer());
            }
        }, 40L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        dismiss(e.getPlayer(), false);
    }

    void shutdown() {
        active.values().forEach(npcs::remove);
        active.clear();
    }
}
