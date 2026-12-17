package local.server.animespawner;

import de.eisi05.npc.api.ai.goals.WanderGoal;
import de.eisi05.npc.api.manager.NpcManager;
import de.eisi05.npc.api.objects.NPC;
import de.eisi05.npc.api.objects.NpcName;
import de.eisi05.npc.api.objects.NpcOption;
import de.eisi05.npc.api.objects.NpcSkin;
import de.eisi05.npc.api.objects.Skin;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

public final class AnimeSpawnerPlugin extends JavaPlugin {
    private static final int NPC_COUNT = 100;
    private static final int SPAWN_INTERVAL_TICKS = 5;
    private static final int MIN_RADIUS = 8;
    private static final int MAX_RADIUS = 32;
    private static final int MAX_LOCATION_ATTEMPTS = 10_000;
    private static final String BATCH_TAG = "anime100-batch";
    private static final List<String> NAME_STARTS = List.of(
            "Aiko", "Akari", "Amaya", "Emi", "Hana", "Hikari", "Kaori", "Kiko",
            "Mika", "Miyu", "Rin", "Sakura", "Sora", "Yui", "Yuki", "Yuna"
    );
    private static final List<String> NAME_ENDS = List.of(
            "Aki", "Amane", "Chiyo", "Fujita", "Hoshino", "Kato", "Kobayashi",
            "Mori", "Nakamura", "Sato", "Shimizu", "Suzuki", "Takahashi",
            "Tanaka", "Watanabe", "Yamamoto"
    );

    private CompletableFuture<List<Skin>> skinLoad;
    private BukkitTask spawnTask;
    private SpawnBatch activeBatch;

    @Override
    public void onEnable() {
        getCommand("anime100").setExecutor(this);
        getCommand("anime").setExecutor(this);
    }

    @Override
    public void onDisable() {
        if (spawnTask != null) {
            spawnTask.cancel();
            spawnTask = null;
        }
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        if (command.getName().equalsIgnoreCase("anime")) {
            return handleAnimeCommand(sender, args);
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("clear")) {
            clearBatch(sender);
            return true;
        }
        if (args.length != 0) {
            sender.sendMessage("Usage: /anime100 [clear]");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Run /anime100 in-game, where you want the NPCs to spawn.");
            return true;
        }
        if (activeBatch != null) {
            sender.sendMessage("An NPC batch is already being created.");
            return true;
        }
        if (countBatchNpcs() > 0) {
            sender.sendMessage("A batch already exists. Run /anime100 clear before creating another.");
            return true;
        }

        List<Location> locations = findSpawnLocations(player);
        if (locations.size() != NPC_COUNT) {
            sender.sendMessage("Could only find " + locations.size()
                    + " safe, loaded locations nearby; no NPCs were created.");
            return true;
        }

        sender.sendMessage("Loading local anime skin textures. No blank-skin NPCs will be spawned.");
        loadSkins().whenComplete((skins, error) -> Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (error != null) {
                getLogger().warning("Could not load local NPC skin textures: " + error.getMessage());
                player.sendMessage("Could not load any NPC skin textures; no NPCs were created.");
                return;
            }
            if (skins.isEmpty()) {
                player.sendMessage("No signed skin textures could be loaded; no NPCs were created.");
                return;
            }
            if (activeBatch != null || countBatchNpcs() > 0) {
                player.sendMessage("An NPC batch was started by another command; nothing was created.");
                return;
            }

            activeBatch = new SpawnBatch(player, locations, skins, createNames());
            spawnTask = Bukkit.getScheduler().runTaskTimer(this, this::spawnNextNpc, 0L,
                    SPAWN_INTERVAL_TICKS);
            player.sendMessage("Creating 100 NPCs with " + skins.size()
                    + " verified skin texture(s), about one every 0.25 seconds.");
        }));
        return true;
    }

    private CompletableFuture<List<Skin>> loadSkins() {
        if (skinLoad != null) {
            return skinLoad;
        }

        File skinDirectory = new File(getDataFolder(), "skins");
        if (!skinDirectory.isDirectory() && !skinDirectory.mkdirs()) {
            return CompletableFuture.failedFuture(
                    new IOException("Could not create skin directory: " + skinDirectory));
        }

        File[] skinFiles = skinDirectory.listFiles(file -> file.isFile()
                && file.getName().toLowerCase(Locale.ROOT).endsWith(".png"));
        if (skinFiles == null || skinFiles.length == 0) {
            return CompletableFuture.failedFuture(
                    new IOException("No PNG skins found in " + skinDirectory));
        }
        Arrays.sort(skinFiles);

        List<CompletableFuture<Skin>> loads = new ArrayList<>();
        for (File file : skinFiles) {
            loads.add(Skin.fetchSkinAsync(file).handle((result, error) -> {
                if (error != null) {
                    getLogger().warning("Could not load skin " + file.getName() + ": "
                            + error.getMessage());
                    return null;
                }
                Skin skin = result.orElse(null);
                if (!hasSignedTexture(skin)) {
                    getLogger().warning("Skin file did not produce a signed texture: "
                            + file.getName());
                    return null;
                }
                return skin;
            }));
        }

        skinLoad = CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> loads.stream()
                        .map(CompletableFuture::join)
                        .filter(skin -> skin != null)
                        .toList());
        skinLoad.whenComplete((skins, error) -> {
            if (error != null || skins.isEmpty()) {
                skinLoad = null;
            } else {
                getLogger().info("Loaded " + skins.size() + " signed NPC skin texture(s).");
            }
        });
        return skinLoad;
    }

    private boolean handleAnimeCommand(CommandSender sender, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("tp")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Run /anime tp <name> in-game.");
                return true;
            }

            String requestedName = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
            List<NPC> matches = NpcManager.getList().stream()
                    .filter(npc -> npc.getTags().contains(BATCH_TAG))
                    .filter(npc -> npc.getNpcName().getName()
                            .toLegacyNoColor(false).equalsIgnoreCase(requestedName))
                    .toList();
            if (matches.isEmpty()) {
                player.sendMessage("No anime NPC named \"" + requestedName + "\" was found.");
                return true;
            }
            if (matches.size() > 1) {
                player.sendMessage("More than one anime NPC is named \"" + requestedName
                        + "\"; use a more specific name.");
                return true;
            }
            if (!player.teleport(matches.get(0).getLocation())) {
                player.sendMessage("Could not teleport you to " + requestedName + ".");
                return true;
            }
            player.sendMessage("Teleported to " + requestedName + ".");
            return true;
        }

        sender.sendMessage("Usage: /anime tp <name>");
        return true;
    }

    private static boolean hasSignedTexture(Skin skin) {
        return skin != null
                && skin.value() != null
                && !skin.value().isBlank()
                && skin.signature() != null
                && !skin.signature().isBlank();
    }

    private void spawnNextNpc() {
        SpawnBatch batch = activeBatch;
        if (batch == null) {
            finishBatch();
            return;
        }
        if (!batch.player().isOnline()) {
            finishBatch();
            return;
        }
        if (batch.nextIndex() >= NPC_COUNT) {
            finishBatch();
            batch.player().sendMessage("Created and saved all 100 textured wandering NPCs.");
            return;
        }

        int index = batch.nextIndex();
        Location location = batch.locations().get(index);
        Skin skin = batch.skins().get(ThreadLocalRandom.current().nextInt(batch.skins().size()));
        NPC npc = null;
        try {
            npc = new NPC(location, createNpcName(batch.names().get(index)));
            npc.addTag(BATCH_TAG);
            npc.setOption(NpcOption.SKIN, NpcSkin.of(skin));
            npc.setOption(NpcOption.LOOK_AT_PLAYER, 8.0);
            npc.addGoal(new WanderGoal(12, location.clone()));
            npc.setEnabled(true);
            npc.startGoals();
            npc.showNpcToAllPlayers();
            npc.save();
            activeBatch = batch.increment();
        } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError exception) {
            if (npc != null) {
                try {
                    npc.delete();
                } catch (IOException deleteError) {
                    exception.addSuppressed(deleteError);
                }
            }

            getLogger().severe("Failed to create NPC " + (index + 1) + "/"
                    + NPC_COUNT + ": " + exception.getMessage());
            batch.player().sendMessage("Stopped at " + index + " NPCs because creation failed: "
                    + exception.getMessage());
            finishBatch();
            return;
        }

        int created = activeBatch.nextIndex();
        if ((created % 10) == 0) {
            batch.player().sendMessage("Created " + created + "/" + NPC_COUNT + " NPCs.");
        }
    }

    private NpcName createNpcName(String name) throws ReflectiveOperationException {
        try {
            Method componentFactory = NpcName.class.getMethod("of", Component.class);
            return (NpcName) componentFactory.invoke(
                    null,
                    Component.text(name, NamedTextColor.LIGHT_PURPLE)
            );
        } catch (NoSuchMethodException exception) {
            Method legacyFactory = NpcName.class.getMethod("ofLegacy", String.class);
            return (NpcName) legacyFactory.invoke(null, "&d" + name);
        }
    }

    private List<Location> findSpawnLocations(Player player) {
        Location origin = player.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return List.of();
        }

        List<Location> locations = new ArrayList<>(NPC_COUNT);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int attempt = 0;
             attempt < MAX_LOCATION_ATTEMPTS && locations.size() < NPC_COUNT;
             attempt++) {
            double angle = random.nextDouble(0, Math.PI * 2);
            double radius = Math.sqrt(random.nextDouble()) * (MAX_RADIUS - MIN_RADIUS)
                    + MIN_RADIUS;
            int x = (int) Math.floor(origin.getX() + Math.cos(angle) * radius);
            int z = (int) Math.floor(origin.getZ() + Math.sin(angle) * radius);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }

            Block surface = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING);
            Block feet = surface.getRelative(0, 1, 0);
            Block head = surface.getRelative(0, 2, 0);
            if (!surface.getType().isSolid()
                    || isHazardous(surface.getType())
                    || !feet.isPassable()
                    || !head.isPassable()) {
                continue;
            }

            Location location = new Location(world, x + 0.5, surface.getY() + 1, z + 0.5);
            if (!world.getWorldBorder().isInside(location) || isTooClose(location, locations)) {
                continue;
            }
            locations.add(location);
        }
        return locations;
    }

    private boolean isTooClose(Location candidate, List<Location> locations) {
        double minimumDistanceSquared = 2.5 * 2.5;
        for (Location existing : locations) {
            if (candidate.distanceSquared(existing) < minimumDistanceSquared) {
                return true;
            }
        }
        return false;
    }

    private boolean isHazardous(Material material) {
        return material == Material.CACTUS
                || material == Material.MAGMA_BLOCK
                || material == Material.CAMPFIRE
                || material == Material.SOUL_CAMPFIRE
                || material == Material.FIRE
                || material == Material.SOUL_FIRE
                || material == Material.POWDER_SNOW
                || material == Material.SWEET_BERRY_BUSH;
    }

    private List<String> createNames() {
        List<String> names = new ArrayList<>(NPC_COUNT);
        Set<String> used = new HashSet<>();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        while (names.size() < NPC_COUNT) {
            String name = NAME_STARTS.get(random.nextInt(NAME_STARTS.size()))
                    + NAME_ENDS.get(random.nextInt(NAME_ENDS.size()));
            if (used.add(name)) {
                names.add(name);
            }
        }
        return names;
    }

    private int countBatchNpcs() {
        return (int) NpcManager.getList().stream()
                .filter(npc -> npc.getTags().contains(BATCH_TAG))
                .count();
    }

    private void clearBatch(CommandSender sender) {
        if (activeBatch != null) {
            sender.sendMessage("Wait for the current spawn batch to finish before clearing it.");
            return;
        }

        List<NPC> batch = NpcManager.getList().stream()
                .filter(npc -> npc.getTags().contains(BATCH_TAG))
                .toList();
        int removed = 0;
        for (NPC npc : batch) {
            try {
                npc.delete();
                removed++;
            } catch (IOException exception) {
                getLogger().severe("Could not delete batch NPC " + npc.getUUID() + ": "
                        + exception.getMessage());
            }
        }
        sender.sendMessage("Removed " + removed + "/" + batch.size() + " NPCs from the /anime100 batch.");
    }

    private void finishBatch() {
        if (spawnTask != null) {
            spawnTask.cancel();
            spawnTask = null;
        }
        activeBatch = null;
    }

    private record SpawnBatch(
            Player player,
            List<Location> locations,
            List<Skin> skins,
            List<String> names,
            int nextIndex
    ) {
        private SpawnBatch(Player player, List<Location> locations, List<Skin> skins, List<String> names) {
            this(player, locations, skins, names, 0);
        }

        private SpawnBatch increment() {
            return new SpawnBatch(player, locations, skins, names, nextIndex + 1);
        }
    }
}
