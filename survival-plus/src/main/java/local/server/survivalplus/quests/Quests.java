package local.server.survivalplus.quests;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.econ.Economy;
import local.server.survivalplus.skills.Skills;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Three daily quests per player plus permanent achievements. */
public final class Quests implements Listener {
    record Template(String key, String type, int amount, String desc, int coins) {
    }

    private static final List<Template> POOL = List.of(
            new Template("slayer", "kill", 25, "Defeat 25 hostile mobs", 120),
            new Template("hunter", "kill", 60, "Defeat 60 hostile mobs", 300),
            new Template("miner", "ore", 30, "Mine 30 ores", 150),
            new Template("deep_miner", "ore", 80, "Mine 80 ores", 350),
            new Template("angler", "fish", 15, "Catch 15 fish", 150),
            new Template("farmer", "harvest", 64, "Harvest 64 crops", 140),
            new Template("big_farmer", "harvest", 200, "Harvest 200 crops", 380),
            new Template("champion", "boss", 1, "Defeat any boss", 600));

    public enum Achievement {
        FIRST_STEPS("Enter the modded world"), SKILLED("Reach level 10 in a skill"), MASTER("Reach level 25 in a skill"),
        WEALTHY("Hold 10,000 coins"), FIRST_BOSS("Defeat a boss"), RAID_LEADER("Defeat Warlord Grakk"),
        REALM_WALKER("Visit all seven realms"), LEGEND("Obtain a legendary item"), WAYFARER("Attune 5 waystones"),
        MASTER_ANGLER("Catch 100 fish"), QUESTER("Complete 10 daily quests"), BEST_FRIEND("Become best friends with a villager"),
        COMPANION("Recruit a companion"), SAVIOR("Finish Hana's story");
        final String desc;

        Achievement(String desc) {
            this.desc = desc;
        }
    }

    public Quests(SurvivalPlus plugin) {
        plugin.command("quests", (s, args) -> {
            if (s instanceof Player p) {
                open(p);
            }
        });
        plugin.command("achievements", (s, args) -> {
            if (s instanceof Player p) {
                openAchievements(p);
            }
        });
    }

    static List<Template> today(Player p) {
        Random r = new Random(LocalDate.now().toEpochDay() * 31 + p.getUniqueId().getMostSignificantBits());
        List<Template> copy = new ArrayList<>(POOL);
        List<Template> out = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            out.add(copy.remove(r.nextInt(copy.size())));
        }
        return out;
    }

    private static YamlConfiguration fresh(Player p) {
        YamlConfiguration y = Data.of(p);
        String day = LocalDate.now().toString();
        if (!day.equals(y.getString("daily.day"))) {
            y.set("daily", null);
            y.set("daily.day", day);
        }
        return y;
    }

    /** Called by other modules: type is kill, ore, fish, harvest or boss. */
    public static void progress(Player p, String type, int amount) {
        YamlConfiguration y = fresh(p);
        for (Template t : today(p)) {
            if (!t.type.equals(type) || y.getBoolean("daily.done." + t.key)) {
                continue;
            }
            int now = y.getInt("daily.progress." + t.key) + amount;
            y.set("daily.progress." + t.key, now);
            if (now >= t.amount) {
                y.set("daily.done." + t.key, true);
                Economy.give(p, t.coins);
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1f);
                Text.send(p, "&aQuest complete: &f" + t.desc + " &6+" + t.coins + " coins");
                if (Data.add(p, "stats.quests", 1) >= 10) {
                    unlock(p, "QUESTER");
                }
            }
        }
    }

    public static void unlock(Player p, String achievement) {
        Achievement a = Achievement.valueOf(achievement);
        List<String> have = new ArrayList<>(Data.of(p).getStringList("achievements"));
        if (have.contains(a.name())) {
            return;
        }
        have.add(a.name());
        Data.of(p).set("achievements", have);
        Economy.give(p, 100);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        Bukkit.broadcast(Text.c("&6✦ &e" + p.getName() + " earned &6" + Text.pretty(a.name()) + "&e: &7" + a.desc));
    }

    public static void checkAchievements(Player p) {
        int best = 0;
        for (Skills.Skill s : Skills.Skill.values()) {
            best = Math.max(best, Skills.level(p, s));
        }
        if (best >= 10) {
            unlock(p, "SKILLED");
        }
        if (best >= 25) {
            unlock(p, "MASTER");
        }
        if (Economy.coins(p) >= 10_000) {
            unlock(p, "WEALTHY");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer != null && e.getEntity() instanceof Enemy) {
            progress(killer, "kill", 1);
            checkAchievements(killer);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (Skills.isOre(e.getBlock().getType())) {
            progress(e.getPlayer(), "ore", 1);
        }
    }

    private void open(Player p) {
        YamlConfiguration y = fresh(p);
        Menu menu = new Menu(1, "Daily Quests");
        int slot = 2;
        for (Template t : today(p)) {
            boolean done = y.getBoolean("daily.done." + t.key);
            int prog = Math.min(t.amount, y.getInt("daily.progress." + t.key));
            menu.set(slot, Items.icon(done ? Material.LIME_DYE : Material.PAPER, (done ? "&a✔ " : "&e") + t.desc,
                    "&7Progress: &f" + prog + "/" + t.amount, "&7Reward: &6" + t.coins + " coins", "&8Resets daily"), null);
            slot += 2;
        }
        menu.set(8, Items.icon(Material.GOLD_INGOT, "&6Achievements", "&7Click to view"), this::openAchievements);
        menu.open(p);
    }

    private void openAchievements(Player p) {
        List<String> have = Data.of(p).getStringList("achievements");
        Menu menu = new Menu(2, "Achievements " + have.size() + "/" + Achievement.values().length);
        int i = 0;
        for (Achievement a : Achievement.values()) {
            boolean got = have.contains(a.name());
            menu.set(i++, Items.icon(got ? Material.DIAMOND : Material.COAL, (got ? "&a" : "&7") + Text.pretty(a.name()), "&f" + a.desc), null);
        }
        menu.open(p);
    }
}
