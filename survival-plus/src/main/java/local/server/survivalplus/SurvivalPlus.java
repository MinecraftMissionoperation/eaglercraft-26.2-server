package local.server.survivalplus;

import local.server.survivalplus.boss.Bosses;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.craft.Recipes;
import local.server.survivalplus.econ.Economy;
import local.server.survivalplus.gear.Enchants;
import local.server.survivalplus.gear.Legendaries;
import local.server.survivalplus.life.Farming;
import local.server.survivalplus.life.Fishing;
import local.server.survivalplus.loot.Loot;
import local.server.survivalplus.magic.Magic;
import local.server.survivalplus.npc.Npcs;
import local.server.survivalplus.npc.Factions;
import local.server.survivalplus.pets.Pets;
import local.server.survivalplus.quests.Quests;
import local.server.survivalplus.realms.Realms;
import local.server.survivalplus.skills.Skills;
import local.server.survivalplus.travel.Backpacks;
import local.server.survivalplus.travel.Waystones;
import local.server.survivalplus.world.Mobs;
import local.server.survivalplus.world.WorldEvents;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.function.BiConsumer;

/** Entry point: wires every module together. Each module registers its own items, recipes and commands. */
public final class SurvivalPlus extends JavaPlugin implements Listener {
    private static SurvivalPlus instance;
    private Data data;
    private Bosses bosses;
    private Npcs npcs;
    private Waystones waystones;

    public static SurvivalPlus get() {
        return instance;
    }

    public Waystones waystones() {
        return waystones;
    }

    /** Binds a command declared in plugin.yml. Errors are reported to the sender instead of a stack trace in chat. */
    public void command(String name, BiConsumer<CommandSender, String[]> handler) {
        PluginCommand cmd = getCommand(name);
        if (cmd == null) {
            getLogger().severe("Command missing from plugin.yml: " + name);
            return;
        }
        cmd.setExecutor((sender, command, label, args) -> {
            try {
                handler.accept(sender, args);
            } catch (RuntimeException e) {
                sender.sendMessage("Something went wrong running /" + name + ". See the server log.");
                getLogger().log(java.util.logging.Level.WARNING, "/" + name + " failed", e);
            }
            return true;
        });
    }

    @Override
    public void onEnable() {
        instance = this;
        Items.init(this);
        data = new Data(this);
        bosses = new Bosses(this);
        Listener[] modules = {
                data, new Menu.Events(), new Economy(this), new Skills(this), new Enchants(this), new Legendaries(this),
                new Magic(this), new Backpacks(this), waystones = new Waystones(this), new Fishing(this), new Farming(this),
                new Quests(this), new Loot(), new Pets(this), bosses, new Realms(this), new Mobs(), new WorldEvents(this),
        };
        for (Listener l : modules) {
            Bukkit.getPluginManager().registerEvents(l, this);
        }
        npcs = new Npcs(this);
        new Factions(this);
        Bukkit.getPluginManager().registerEvents(npcs, this);
        // Recipes last: they reference items registered by the modules above.
        Bukkit.getPluginManager().registerEvents(new Recipes(this), this);
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("SurvivalPlus enabled.");
    }

    @Override
    public void onDisable() {
        if (npcs != null) {
            npcs.shutdown();
        }
        if (bosses != null) {
            bosses.shutdown();
        }
        if (data != null) {
            data.saveAll();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        local.server.survivalplus.quests.Quests.unlock(e.getPlayer(), "FIRST_STEPS");
    }
}
