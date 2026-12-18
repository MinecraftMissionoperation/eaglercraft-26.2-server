package local.server.survivalplus.npc;

import de.eisi05.npc.api.ai.goals.WanderGoal;
import de.eisi05.npc.api.enums.ClickActionType;
import de.eisi05.npc.api.events.NpcDamageEvent;
import de.eisi05.npc.api.events.NpcInteractEvent;
import de.eisi05.npc.api.manager.NpcManager;
import de.eisi05.npc.api.objects.NPC;
import de.eisi05.npc.api.objects.NpcName;
import de.eisi05.npc.api.objects.NpcOption;
import de.eisi05.npc.api.objects.NpcSkin;
import de.eisi05.npc.api.objects.Skin;
import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.econ.Economy;
import local.server.survivalplus.quests.Quests;
import local.server.survivalplus.skills.Skills;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Sakura Village: characters, skins, dialogue, friendship, gifts, story quests and shops. */
public final class Npcs implements Listener {
    static final String TAG = "sp:village";
    static final int MAX_FRIENDSHIP = 1000;
    static final int RECRUIT_AT = 500;
    private static final String[] TIERS = {"Stranger", "Acquaintance", "Friend", "Close Friend", "Best Friend"};
    private static final int[] TIER_AT = {0, 100, 250, 500, 1000};

    final SurvivalPlus plugin;
    final Map<String, Character> characters = new LinkedHashMap<>();
    private final Map<String, Skin> skins = new HashMap<>();
    private final Map<String, NPC> spawned = new HashMap<>();
    private final Map<UUID, QuestOffer> offers = new HashMap<>();
    private record QuestOffer(String character, String quest) { }
    private final YamlConfiguration skinCache;
    private final File skinCacheFile;
    private final File villageFile;
    private boolean buildingVillage;
    final Companions companions;
    private final NpcSkinRegistry skinRegistry;

    public Npcs(SurvivalPlus plugin) {
        this.plugin = plugin;
        skinRegistry = new NpcSkinRegistry(plugin);
        File chars = new File(plugin.getDataFolder(), "characters.yml");
        if (!chars.exists()) {
            plugin.saveResource("characters.yml", false);
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(chars);
        YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                new InputStreamReader(plugin.getResource("characters.yml"), StandardCharsets.UTF_8));
        File scenesFile = new File(plugin.getDataFolder(), "village-scenes.yml");
        if (!scenesFile.exists()) plugin.saveResource("village-scenes.yml", false);
        YamlConfiguration scenes = YamlConfiguration.loadConfiguration(scenesFile);
        if (cfg.getKeys(false).isEmpty()) { // fall back to the bundled file if the edited copy is broken
            cfg = defaults;
        }
        for (String id : cfg.getKeys(false)) {
            if (cfg.isConfigurationSection(id)) {
                Character character = Character.load(id, cfg.getConfigurationSection(id), defaults.getConfigurationSection(id));
                if (scenes.getBoolean("enabled", true)) character = character.withScenes(scenes.getConfigurationSection(id));
                characters.put(id, character);
            }
        }
        skinCacheFile = new File(plugin.getDataFolder(), "skin-cache.yml");
        skinCache = YamlConfiguration.loadConfiguration(skinCacheFile);
        villageFile = new File(plugin.getDataFolder(), "village.yml");
        companions = new Companions(this);
        Bukkit.getPluginManager().registerEvents(companions, plugin);

        plugin.command("talk", (s, args) -> {
            if (s instanceof Player p && args.length >= 2) {
                onChoice(p, args[0], args[1]);
            }
        });
        plugin.command("friends", (s, args) -> {
            if (s instanceof Player p) {
                friendsMenu(p);
            }
        });
        plugin.command("village", (s, args) -> {
            if (!(s instanceof Player p)) {
                return;
            }
            Location origin = villageOrigin();
            if (args.length == 1 && args[0].equalsIgnoreCase("rebuild")) {
                if (p.hasPermission("survivalplus.admin")) startVillageBuild(p);
                else Text.send(p, "&cYou do not have permission to rebuild the village.");
            } else if (origin != null) {
                p.teleportAsync(origin);
            }
        });
        // NpcPlugin loads its API only after the server finishes starting, so wait for it.
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (de.eisi05.npc.api.NpcApi.config == null) {
                return;
            }
            task.cancel();
            loadSkins();
            // Remove stale companions before starting new ones for online players.
            for (NPC old : new ArrayList<>(NpcManager.getList())) {
                if (old.getTags().contains(Companions.TAG)) remove(old);
            }
            setupVillage();
            companions.ready();
        }, 1L, 20L);
    }

    // ---- skins ----

    /** Extracts the bundled skins, then signs any that are not cached yet through MineSkin, one at a time. */
    private void loadSkins() {
        File dir = new File(plugin.getDataFolder(), "skins");
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (Character c : characters.values()) {
            for (String file : c.outfits()) {
                if (!new File(dir, file).exists() && plugin.getResource("skins/" + file) != null) {
                    plugin.saveResource("skins/" + file, false);
                }
                String key = "skins." + file.replace('.', '_');
                if (skinCache.isString(key + ".value")) {
                    skins.put(file, new Skin(file, skinCache.getString(key + ".value"), skinCache.getString(key + ".signature")));
                    continue;
                }
                File f = new File(dir, file);
                if (!f.exists()) {
                    continue;
                }
                // MineSkin rate-limits anonymous uploads: space requests out and retry failures.
                chain = chain.thenCompose(v -> CompletableFuture.runAsync(() -> { }, CompletableFuture.delayedExecutor(7, TimeUnit.SECONDS)))
                        .thenCompose(v -> sign(f, 1))
                        .thenAccept(skin -> Bukkit.getScheduler().runTask(plugin, () -> {
                            if (skin.isPresent()) {
                                skins.put(file, skin.get());
                                skinCache.set(key + ".value", skin.get().value());
                                skinCache.set(key + ".signature", skin.get().signature());
                                save(skinCache, skinCacheFile);
                                refreshSkin(file);
                            } else {
                                plugin.getLogger().warning("Could not sign skin " + file + " through MineSkin; will retry next start.");
                            }
                        }));
            }
        }
    }

    private CompletableFuture<Optional<Skin>> sign(File f, int attempt) {
        return Skin.fetchSkinAsync(f)
                .handle((r, e) -> e == null && r != null && r.isPresent() && r.get().signature() != null ? r : Optional.<Skin>empty())
                .thenCompose(r -> r.isPresent() || attempt >= 3 ? CompletableFuture.completedFuture(r)
                        : CompletableFuture.runAsync(() -> { }, CompletableFuture.delayedExecutor(20L * attempt, TimeUnit.SECONDS))
                        .thenCompose(v -> sign(f, attempt + 1)));
    }

    Skin skin(Character c, int outfit) {
        if (c.outfits().isEmpty()) {
            return null;
        }
        return skins.get(c.outfits().get(Math.floorMod(outfit, c.outfits().size())));
    }

    private void refreshSkin(String file) {
        Location origin = villageOrigin();
        for (Character c : characters.values()) {
            if (origin != null && !c.outfits().isEmpty() && c.outfits().get(0).equals(file)) {
                NPC old = spawned.remove(c.id());
                if (old != null) {
                    // A fresh UUID makes clients request the newly available skin.
                    remove(old);
                    spawnVillager(c, origin);
                }
            }
        }
        companions.refreshSkin(file);
    }

    void applySkin(NPC npc, Skin skin) {
        if (skin == null) {
            return;
        }
        skinRegistry.publish(npc, skin);
        npc.setOption(NpcOption.SKIN, NpcSkin.of(skin));
        npc.updateSkin(Bukkit.getOnlinePlayers().toArray(Player[]::new));
    }

    // ---- village ----

    Location villageOrigin() {
        YamlConfiguration v = YamlConfiguration.loadConfiguration(villageFile);
        World w = Bukkit.getWorld(v.getString("world", ""));
        if (w == null || !v.contains("origin")) {
            return null;
        }
        return new Location(w, v.getDouble("origin.x"), v.getDouble("origin.y"), v.getDouble("origin.z"));
    }

    private void setupVillage() {
        Location origin = villageOrigin();
        if (origin == null) {
            startVillageBuild(null);
            return;
        }
        spawnVillagers(origin);
    }

    private void startVillageBuild(Player requester) {
        if (buildingVillage) {
            if (requester != null) Text.send(requester, "&eVillage construction is already running.");
            return;
        }
        buildingVillage = true;
        if (requester != null) Text.send(requester, "&eFinding a dry, level site. The old village will be kept.");
        World w = Bukkit.getWorlds().getFirst();
        try {
            Village.build(w, plugin).whenComplete((built, error) -> Bukkit.getScheduler().runTask(plugin,
                    () -> finishVillageBuild(w, requester, built, error)));
        } catch (RuntimeException error) {
            finishVillageBuild(w, requester, null, error);
        }
    }

    private void finishVillageBuild(World w, Player requester, Location built, Throwable error) {
        buildingVillage = false;
        if (error != null) {
            plugin.getLogger().warning("Could not create Sakura Village: " + error.getMessage());
            if (requester != null && requester.isOnline()) Text.send(requester, "&cVillage construction failed. Existing village kept.");
            return;
        }
        YamlConfiguration v = YamlConfiguration.loadConfiguration(villageFile);
        v.set("world", w.getName());
        v.set("origin.x", built.getX());
        v.set("origin.y", built.getY());
        v.set("origin.z", built.getZ());
        Path staged = null;
        try {
            staged = Files.createTempFile(villageFile.toPath().getParent(), "village-", ".tmp");
            v.save(staged.toFile());
            try {
                Files.move(staged, villageFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(staged, villageFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            plugin.getLogger().warning("Could not save new village location: " + failure.getMessage());
            if (requester != null && requester.isOnline()) Text.send(requester, "&cCould not save the new village location. Existing village kept.");
            return;
        } finally {
            if (staged != null) {
                try { Files.deleteIfExists(staged); } catch (IOException ignored) { }
            }
        }
        plugin.getLogger().info("Built Sakura Village at " + built.getBlockX() + ", " + built.getBlockY() + ", " + built.getBlockZ());
        spawnVillagers(built);
        if (requester != null && requester.isOnline()) Text.send(requester, "&aSakura Village rebuilt at a new surface site.");
    }

    private void spawnVillagers(Location origin) {
        // Villagers are recreated on every start from characters.yml, so edits apply and nothing goes stale.
        for (NPC old : new ArrayList<>(NpcManager.getList())) {
            if (old.getTags().contains(TAG)) {
                remove(old);
            }
        }
        spawned.clear();
        for (Character c : characters.values()) {
            spawnVillager(c, origin);
        }
    }

    private void spawnVillager(Character c, Location origin) {
        List<Location> homes = Village.homes(origin);
        Location home = homes.get(c.home() < 0 ? homes.size() - 1 : Math.min(c.home(), homes.size() - 2));
        NPC npc = new NPC(home, NpcName.of(Text.c(c.display() + " &7" + c.title())));
        npc.addTag(TAG);
        npc.addTag("sp:char:" + c.id());
        npc.setOption(NpcOption.LOOK_AT_PLAYER, 6.0);
        npc.addGoal(new WanderGoal(4, home.clone()));
        Skin skin = skin(c, 0);
        if (skin != null) {
            skinRegistry.publish(npc, skin);
            npc.setOption(NpcOption.SKIN, NpcSkin.of(skin));
        }
        npc.setEnabled(true);
        npc.startGoals();
        npc.showNpcToAllPlayers();
        spawned.put(c.id(), npc);
    }

    void remove(NPC npc) {
        skinRegistry.remove(npc);
        try {
            npc.delete();
        } catch (IOException | RuntimeException e) {
            npc.hideNpcFromAllPlayers();
            NpcManager.removeNPC(npc);
        }
    }

    public void shutdown() {
        companions.shutdown();
        spawned.values().forEach(this::remove);
        spawned.clear();
    }

    static String charId(NPC npc) {
        for (String t : npc.getTags()) {
            if (t.startsWith("sp:char:")) {
                return t.substring(8);
            }
        }
        return null;
    }

    // ---- interaction ----

    @EventHandler
    public void onInteract(NpcInteractEvent e) {
        NPC npc = e.getNpc();
        String id = charId(npc);
        if (id == null) {
            return;
        }
        e.setCancelled(true);
        if (e.getAction() == ClickActionType.LEFT) {
            return; // villagers can't be hit
        }
        Character c = characters.get(id);
        Player p = e.getPlayer();
        if (c == null) {
            return;
        }
        if (companions.isCompanion(npc)) {
            companions.onClick(p, npc, c);
            return;
        }
        npc.lookAtPlayer(p);
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (gift(p, c, hand)) {
            return;
        }
        dailyTalk(p, c);
        node(p, c, "start");
    }

    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!Data.of(p).getBoolean("village_hint")) {
            Data.of(p).set("village_hint", true);
            Bukkit.getScheduler().runTaskLater(plugin, () -> Text.send(p,
                    "&dSakura Village &7welcomes travellers! Type &e/village &7to visit, then talk to &dHana&7."), 60L);
        }
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        offers.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onHurt(NpcDamageEvent e) {
        if (e.getNpc().getTags().contains(TAG)) {
            e.setCancelled(true);
        }
    }

    // ---- friendship ----

    static int friendship(Player p, String id) {
        return Data.of(p).getInt("npc." + id + ".friendship");
    }

    static String tier(int f) {
        for (int i = TIER_AT.length - 1; i >= 0; i--) {
            if (f >= TIER_AT[i]) {
                return TIERS[i];
            }
        }
        return TIERS[0];
    }

    void addFriendship(Player p, Character c, int amount) {
        int before = friendship(p, c.id());
        int after = Math.min(MAX_FRIENDSHIP, before + amount);
        Data.of(p).set("npc." + c.id() + ".friendship", after);
        if (after == before) {
            return;
        }
        p.sendActionBar(Text.c(c.display() + " &7♥ " + after + "/" + MAX_FRIENDSHIP + " &8(" + tier(after) + ")"));
        if (!tier(after).equals(tier(before))) {
            Text.send(p, c.display() + " &7now considers you a &d" + tier(after) + "&7!");
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
            if (after >= RECRUIT_AT && before < RECRUIT_AT && c.recruitable()) {
                Text.send(p, c.display() + " &7would happily join you on adventures. Ask them!");
            }
        }
        if (after >= MAX_FRIENDSHIP) {
            Quests.unlock(p, "BEST_FRIEND");
        }
    }

    private void dailyTalk(Player p, Character c) {
        String today = LocalDate.now().toString();
        String path = "npc." + c.id() + ".talked";
        if (!today.equals(Data.of(p).getString(path))) {
            Data.of(p).set(path, today);
            addFriendship(p, c, 10);
        }
    }

    private boolean gift(Player p, Character c, ItemStack hand) {
        int gain = c.loves().stream().anyMatch(s -> Character.matches(hand, s)) ? 60
                : c.likes().stream().anyMatch(s -> Character.matches(hand, s)) ? 25 : 0;
        if (gain == 0) {
            return false;
        }
        String today = LocalDate.now().toString();
        String dayPath = "npc." + c.id() + ".gift_day";
        String countPath = "npc." + c.id() + ".gifts";
        if (!today.equals(Data.of(p).getString(dayPath))) {
            Data.of(p).set(dayPath, today);
            Data.of(p).set(countPath, 0);
        }
        if (Data.of(p).getInt(countPath) >= 3) {
            say(p, c, "You've already given me so much today! Thank you though.");
            return true;
        }
        Data.add(p, countPath, 1);
        hand.setAmount(hand.getAmount() - 1);
        say(p, c, gain > 30 ? "For me?! This is my favourite! Thank you so much!" : "Oh, how thoughtful. Thank you!");
        p.getWorld().spawnParticle(Particle.HEART, spawned.containsKey(c.id()) ? spawned.get(c.id()).getLocation().add(0, 2.2, 0) : p.getLocation(), 5, 0.3, 0.2, 0.3);
        addFriendship(p, c, gain);
        return true;
    }

    // ---- dialogue ----

    void say(Player p, Character c, String text) {
        Text.send(p, c.display() + "&7: &f" + text.replace("{player}", p.getName()));
    }

    void node(Player p, Character c, String key) {
        Character.Node n = c.dialogue().get(key);
        if (n == null) {
            return;
        }
        say(p, c, n.text());
        int f = friendship(p, c.id());
        Component line = Component.empty();
        for (Character.Option o : n.options()) {
            if (f < o.min()) {
                continue;
            }
            if ("recruit".equals(o.action()) && (!c.recruitable() || companions.activeId(p) != null && companions.activeId(p).equals(c.id()))) {
                continue;
            }
            String choice = o.go() != null ? "goto:" + o.go() : o.action();
            line = line.append(Text.c(" &8[&e" + o.text() + "&8]")
                    .clickEvent(ClickEvent.runCommand("/talk " + c.id() + " " + choice))
                    .hoverEvent(HoverEvent.showText(Text.c("&7Click to choose"))));
        }
        p.sendMessage(line);
    }

    /** Clickable chat runs /talk; players must still be near the character, so links can't be used remotely. */
    private void onChoice(Player p, String id, String choice) {
        Character c = characters.get(id);
        if (c == null || !near(p, id)) {
            return;
        }
        if ("accept".equals(choice)) {
            QuestOffer offer = offers.get(p.getUniqueId());
            if (offer != null && offer.character().equals(id)) {
                boolean scene = offer.quest().startsWith("scene_");
                Character.Quest current = currentQuest(p, c, scene);
                if (current == null || !offer.quest().equals(current.id())) return;
                offers.remove(p.getUniqueId());
                quest(p, c, true, scene);
            }
            return;
        }
        if (!DialogueAccess.allows(c.dialogue(), friendship(p, id), choice)) return;
        if (choice.startsWith("goto:")) {
            node(p, c, choice.substring(5));
            return;
        }
        switch (choice) {
            case "quest" -> quest(p, c, false, false);
            case "scene_quest" -> quest(p, c, false, true);
            case "shop" -> shop(p, c);
            case "recruit" -> companions.recruit(p, c);
            case "outfit" -> companions.toggleOutfit(p, c);
            case "guide" -> guide(p, c);
            default -> {
            }
        }
    }

    private boolean near(Player p, String id) {
        NPC v = spawned.get(id);
        if (v != null && v.getLocation().getWorld() == p.getWorld() && v.getLocation().distanceSquared(p.getLocation()) < 100) {
            return true;
        }
        return id.equals(companions.activeId(p)) && companions.near(p);
    }

    private void guide(Player p, Character c) {
        say(p, c, "Here's how adventurers grow strong around here:");
        for (String line : List.of(
                "&e/skills &7- spend skill points on perk trees",
                "&e/quests &7- daily quests; &e/achievements &7- milestones",
                "&e/market&7, &e/sell&7, &e/bal &7- trade for coins",
                "&e/realm &7- the seven realms; craft their keys",
                "&e/friends &7- your friendships; &e/companion &7- your partner",
                "&e/factions &7- your standing with the village groups",
                "&7Put runes on gear in an anvil. Fish, farm and explore for rare loot!")) {
            Text.send(p, "  " + line);
        }
    }

    // ---- quests ----

    private Character.Quest currentQuest(Player p, Character c, boolean scene) {
        List<String> done = Data.of(p).getStringList("npc." + c.id() + ".done");
        for (Character.Quest q : c.quests()) {
            if (q.id() != null && q.id().startsWith("scene_") == scene && !done.contains(q.id())) {
                return q;
            }
        }
        return null;
    }

    private void quest(Player p, Character c, boolean accept, boolean scene) {
        Character.Quest q = currentQuest(p, c, scene);
        String activePath = "npc." + c.id() + ".active";
        String active = Data.of(p).getString(activePath);
        if (active != null && (q == null || !active.equals(q.id()))) {
            say(p, c, "Let's finish your current request before starting another.");
            return;
        }
        if (q == null) {
            say(p, c, "You've helped with everything I could ask for. Thank you!");
            return;
        }
        if (!q.id().equals(Data.of(p).getString(activePath))) {
            if (!accept) {
                say(p, c, q.text());
                offers.put(p.getUniqueId(), new QuestOffer(c.id(), q.id()));
                p.sendMessage(Text.c(" &8[&aAccept&8]").clickEvent(ClickEvent.runCommand("/talk " + c.id() + " accept")));
                return;
            }
            Data.of(p).set(activePath, q.id());
            Data.of(p).set("npc." + c.id() + ".progress", 0);
            Text.send(p, "&aQuest accepted. &7(" + c.name() + ": " + describe(q) + ")");
            if (!complete(p, c, q)) {
                return;
            }
        }
        if (complete(p, c, q)) {
            finish(p, c, q);
        } else {
            say(p, c, "How is it going? " + describe(q) + progressText(p, c, q));
        }
    }

    private static String describe(Character.Quest q) {
        String target = q.target() == null ? "" : Text.pretty(q.target().replace("sp:", "").toUpperCase());
        return switch (q.type()) {
            case "have" -> "Bring " + q.amount() + " " + target + ".";
            case "kill" -> "Defeat " + q.amount() + " " + ("ANY_HOSTILE".equals(q.target()) ? "monsters" : target) + ".";
            case "boss" -> "Defeat the " + target + ".";
            case "realm" -> "Visit the " + target + ".";
            case "skill" -> "Reach " + target + " level " + q.amount() + ".";
            case "friendship" -> "Befriend " + target + " (" + q.amount() + "♥).";
            default -> q.text();
        };
    }

    private String progressText(Player p, Character c, Character.Quest q) {
        return "kill".equals(q.type()) ? " &8(" + Data.of(p).getInt("npc." + c.id() + ".progress") + "/" + q.amount() + ")" : "";
    }

    private boolean complete(Player p, Character c, Character.Quest q) {
        return switch (q.type()) {
            case "have" -> count(p, q.target()) >= q.amount();
            case "kill" -> Data.of(p).getInt("npc." + c.id() + ".progress") >= q.amount();
            case "boss" -> Data.of(p).getInt("bosses." + q.target()) >= q.amount();
            case "realm" -> Data.of(p).getStringList("realms").contains(q.target());
            case "skill" -> Skills.level(p, Skills.Skill.valueOf(q.target())) >= q.amount();
            case "friendship" -> friendship(p, q.target()) >= q.amount();
            default -> false;
        };
    }

    private static int count(Player p, String spec) {
        int n = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (Character.matches(s, spec)) {
                n += s.getAmount();
            }
        }
        return n;
    }

    private static void takeItems(Player p, String spec, int amount) {
        ItemStack[] contents = p.getInventory().getStorageContents();
        for (ItemStack s : contents) {
            if (amount <= 0) {
                break;
            }
            if (Character.matches(s, spec)) {
                int used = Math.min(amount, s.getAmount());
                s.setAmount(s.getAmount() - used);
                amount -= used;
            }
        }
        p.getInventory().setStorageContents(contents);
    }

    private void finish(Player p, Character c, Character.Quest q) {
        if ("have".equals(q.type()) && q.take()) {
            takeItems(p, q.target(), q.amount());
        }
        List<String> done = new ArrayList<>(Data.of(p).getStringList("npc." + c.id() + ".done"));
        done.add(q.id());
        Data.of(p).set("npc." + c.id() + ".done", done);
        Factions.reportQuest(p, c.id(), q.id().startsWith("scene_"));
        Data.of(p).set("npc." + c.id() + ".active", null);
        say(p, c, q.done());
        if (q.coins() > 0) {
            Economy.give(p, q.coins());
        }
        for (String spec : q.items()) {
            ItemStack item = Character.item(spec, 1);
            if (item != null) {
                p.getInventory().addItem(item).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
            }
        }
        Text.send(p, "&aStory quest complete! &6+" + q.coins() + " coins");
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
        addFriendship(p, c, q.friendship());
        if (q.achievement() != null) {
            Quests.unlock(p, q.achievement());
        }
    }

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        Player p = e.getEntity().getKiller();
        if (p == null) {
            return;
        }
        ConfigurationSection npcData = Data.of(p).getConfigurationSection("npc");
        if (npcData == null) {
            return;
        }
        for (String id : npcData.getKeys(false)) {
            Character c = characters.get(id);
            String active = npcData.getString(id + ".active");
            if (c == null || active == null) {
                continue;
            }
            c.quests().stream().filter(q -> q.id().equals(active) && "kill".equals(q.type())).findFirst().ifPresent(q -> {
                boolean match = "ANY_HOSTILE".equals(q.target()) ? e.getEntity() instanceof Enemy
                        : e.getEntityType() == EntityType.fromName(q.target().toLowerCase());
                if (match && Data.add(p, "npc." + id + ".progress", 1) == q.amount()) {
                    Text.send(p, c.display() + " &7would like to hear about your hunt!");
                }
            });
        }
    }

    // ---- shops and menus ----

    private void shop(Player p, Character c) {
        shop(p, c, 0);
    }

    private void shop(Player p, Character c, int page) {
        if (c.shop().isEmpty()) {
            say(p, c, "I don't have anything to sell, sorry!");
            return;
        }
        int pages = Math.max(1, (c.shop().size() + 44) / 45);
        int selected = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(pages > 1 ? 6 : (c.shop().size() + 8) / 9, c.name() + "'s Shop");
        int slot = 0;
        int f = friendship(p, c.id());
        double discount = f >= 500 ? 0.8 : f >= 250 ? 0.9 : 1.0; // friends get a discount
        int start = selected * 45;
        for (Character.ShopEntry entry : c.shop().subList(start, Math.min(start + 45, c.shop().size()))) {
            ItemStack item = Character.item(entry.item(), entry.amount());
            if (item == null) {
                continue;
            }
            long price = Math.max(1, Math.round(entry.price() * discount));
            ItemStack icon = item.clone();
            icon.editMeta(m -> {
                List<Component> lore = m.hasLore() ? new ArrayList<>(m.lore()) : new ArrayList<>();
                lore.add(Text.c("&6Price: " + price + " coins" + (discount < 1 ? " &a(friend discount)" : "")));
                lore.add(Text.c("&eClick to buy"));
                m.lore(lore);
            });
            menu.set(slot++, icon, buyer -> {
                if (!Economy.take(buyer, price)) {
                    Text.send(buyer, "&cYou need " + price + " coins.");
                    return;
                }
                buyer.getInventory().addItem(item.clone()).values().forEach(left -> buyer.getWorld().dropItemNaturally(buyer.getLocation(), left));
                buyer.playSound(buyer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
            });
        }
        if (selected > 0) menu.set(45, Items.icon(Material.ARROW, "&ePrevious page"), v -> shop(v, c, selected - 1));
        if (selected + 1 < pages) menu.set(53, Items.icon(Material.ARROW, "&eNext page"), v -> shop(v, c, selected + 1));
        menu.open(p);
    }

    private void friendsMenu(Player p) {
        friendsMenu(p, 0);
    }

    private void friendsMenu(Player p, int page) {
        List<Character> villagers = new ArrayList<>(characters.values());
        int pages = Math.max(1, (villagers.size() + 44) / 45);
        int selected = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(villagers.size() > 9 ? 6 : 1, "Friendships");
        int slot = 0;
        int start = selected * 45;
        for (Character c : villagers.subList(start, Math.min(start + 45, villagers.size()))) {
            int f = friendship(p, c.id());
            int hearts = f * 10 / MAX_FRIENDSHIP;
            menu.set(slot++, Items.icon(f >= RECRUIT_AT ? Material.RED_WOOL : f >= 250 ? Material.PINK_WOOL : Material.WHITE_WOOL,
                    c.display() + " &7" + c.title(),
                    "&c" + "♥".repeat(hearts) + "&8" + "♥".repeat(10 - hearts),
                    "&7" + f + "/" + MAX_FRIENDSHIP + " &8(" + tier(f) + ")",
                    c.recruitable() ? (f >= RECRUIT_AT ? "&aCan join you as a companion" : "&8Companion at " + RECRUIT_AT + "♥") : "&8Stays in the village",
                    "&8Likes: " + String.join(", ", c.likes().stream().map(s -> Text.pretty(s.replace("sp:", "").toUpperCase())).toList())), null);
        }
        if (selected > 0) menu.set(45, Items.icon(Material.ARROW, "&ePrevious page"), v -> friendsMenu(v, selected - 1));
        if (selected + 1 < pages) menu.set(53, Items.icon(Material.ARROW, "&eNext page"), v -> friendsMenu(v, selected + 1));
        menu.open(p);
    }

    static void save(YamlConfiguration y, File f) {
        try {
            y.save(f);
        } catch (IOException e) {
            SurvivalPlus.get().getLogger().warning("Could not save " + f.getName() + ": " + e.getMessage());
        }
    }
}
