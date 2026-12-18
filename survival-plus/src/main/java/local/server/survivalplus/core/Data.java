package local.server.survivalplus.core;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-player YAML files under plugins/SurvivalPlus/players. Modules read and write by path. */
public final class Data implements Listener {
    private static Data instance;
    private final JavaPlugin plugin;
    private final File dir;
    private final Map<UUID, YamlConfiguration> cache = new HashMap<>();

    public Data(JavaPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "players");
        dir.mkdirs();
        instance = this;
        Bukkit.getScheduler().runTaskTimer(plugin, this::saveAll, 6000L, 6000L);
    }

    public static YamlConfiguration of(OfflinePlayer p) {
        return of(p.getUniqueId());
    }

    public static YamlConfiguration of(UUID id) {
        return instance.cache.computeIfAbsent(id, u -> YamlConfiguration.loadConfiguration(instance.file(u)));
    }

    public static int add(OfflinePlayer p, String path, int amount) {
        YamlConfiguration y = of(p);
        int v = y.getInt(path) + amount;
        y.set(path, v);
        return v;
    }

    /** Saves and evicts players that are offline (used after editing an offline player's file). */
    public static void saveOffline(UUID id) {
        instance.save(id);
        if (Bukkit.getPlayer(id) == null) {
            instance.cache.remove(id);
        }
    }

    private File file(UUID id) {
        return new File(dir, id + ".yml");
    }

    private void save(UUID id) {
        YamlConfiguration y = cache.get(id);
        if (y == null) {
            return;
        }
        try {
            y.save(file(id));
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save player data " + id + ": " + e.getMessage());
        }
    }

    public void saveAll() {
        for (UUID id : cache.keySet().toArray(UUID[]::new)) {
            saveOffline(id);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        // Run after every module's quit handler has written its state.
        UUID id = e.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> saveOffline(id));
    }
}
