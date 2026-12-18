package local.server.survivalplus.qa;

import local.server.survivalplus.core.Items;
import local.server.survivalplus.realms.Realm;
import local.server.survivalplus.skills.Skills;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.File;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/** Runtime checks for the disposable Docker stack. Never install on a live server. */
public final class RuntimeSmoke extends JavaPlugin {
    @Override
    public void onEnable() {
        if (!"1".equals(System.getenv("SURVIVALPLUS_DISPOSABLE_TEST"))
                || !Files.exists(Path.of("/.dockerenv")) || !Files.exists(Path.of("/srv/.survivalplus-disposable"))) {
            getLogger().severe("Disposable test environment required.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        Bukkit.getScheduler().runTask(this, this::runChecks);
    }

    private void runChecks() {
        try {
            int items = 0;
            for (String id : Items.ids()) {
                ItemStack original = Items.make(id);
                ItemStack restored = Items.decode(Items.encode(original));
                check(id.equals(Items.id(restored)) && original.isSimilar(restored), "Item round trip: " + id);
                items++;
            }
            check(items > 30, "Custom item registry is incomplete");
            String first = Items.uid(Items.makeUnique("backpack"));
            String second = Items.uid(Items.makeUnique("backpack"));
            check(first != null && !first.equals(second), "Backpack IDs");
            for (String recipe : new String[]{"backpack", "large_backpack", "waystone", "arcane_wand", "key_enchanted_forest", "war_horn"}) {
                check(Bukkit.getRecipe(Items.key(recipe)) != null, "Recipe missing: " + recipe);
            }
            check(Skills.levelFor(Skills.xpFor(10)) == 10, "Skill level boundary");
            checkVillageContent("characters.yml");
            checkVillageContent("village-scenes.yml");
            getLogger().info("Validated " + items + " items, recipes and skill levels.");
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (Realm realm : Realm.values()) chain = chain.thenCompose(v -> checkRealm(realm));
            chain.whenComplete((v, error) -> {
                if (error == null) getLogger().info("QA PASS: all realm chunks generated.");
                else getLogger().log(Level.SEVERE, "QA FAIL: realm generation", error);
            });
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "QA FAIL: item and recipe checks", e);
        }
    }

    private void checkVillageContent(String file) {
        var path = new File("/srv/modded/plugins/SurvivalPlus", file);
        check(path.isFile(), "Missing village configuration: " + file);
        var config = YamlConfiguration.loadConfiguration(path);
        for (String id : config.getKeys(false)) {
            ConfigurationSection character = config.getConfigurationSection(id);
            if (character == null) continue;
            for (Map<?, ?> quest : character.getMapList("quests")) {
                String type = String.valueOf(quest.get("type"));
                String target = String.valueOf(quest.get("target"));
                if (type.equals("have")) checkItem(target);
                if (type.equals("skill")) Skills.Skill.valueOf(target);
                if (type.equals("realm")) Realm.valueOf(target.toUpperCase(java.util.Locale.ROOT));
                if (quest.get("reward") instanceof Map<?, ?> reward && reward.get("items") instanceof java.util.List<?> items) {
                    for (Object item : items) checkItem(String.valueOf(item));
                }
            }
            for (Map<?, ?> entry : character.getMapList("shop")) checkItem(String.valueOf(entry.get("item")));
        }
    }

    private static void checkItem(String spec) {
        boolean exists = spec.startsWith("sp:") ? Items.exists(spec.substring(3)) : Material.matchMaterial(spec) != null;
        check(exists, "Unknown village item: " + spec);
    }

    private CompletableFuture<Void> checkRealm(Realm realm) {
        World world = Bukkit.getWorld(realm.worldName());
        if (world == null) return CompletableFuture.failedFuture(new IllegalStateException("Missing " + realm.id()));
        return world.getChunkAtAsync(32, 32, true).thenCompose(chunk -> {
            CompletableFuture<Void> result = new CompletableFuture<>();
            Bukkit.getScheduler().runTask(this, () -> {
                try {
                    check(chunk.isLoaded(), "Chunk unloaded: " + realm.id());
                    check(world.getBiome(520, 64, 520) == realm.biome, "Biome: " + realm.id());
                    getLogger().info("Generated realm chunk: " + realm.id());
                    result.complete(null);
                } catch (RuntimeException e) {
                    result.completeExceptionally(e);
                }
            });
            return result;
        });
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
