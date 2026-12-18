package local.server.survivalplus.npc;

import de.eisi05.npc.api.objects.NPC;
import de.eisi05.npc.api.objects.Skin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.UUID;

/** Publishes only NPC profiles to the local proxy. The proxy independently verifies signatures. */
final class NpcSkinRegistry {
    private final Path directory = Path.of(System.getProperty("survivalplus.npcSkinDirectory", "../velocity/npc-skins"));
    private final JavaPlugin plugin;
    private boolean warned;

    NpcSkinRegistry(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    void publish(NPC npc, Skin skin) {
        if (skin == null || skin.value() == null || skin.signature() == null) return;
        Path temp = null;
        try {
            Files.createDirectories(directory);
            temp = Files.createTempFile(directory, ".profile-", ".tmp");
            Properties props = new Properties();
            props.setProperty("value", skin.value());
            props.setProperty("signature", skin.signature());
            try (OutputStream out = Files.newOutputStream(temp)) { props.store(out, "SurvivalPlus NPC profile"); }
            Path target = file(npc.getUUID());
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            if (!warned) plugin.getLogger().warning("Cannot publish NPC skins to " + directory + ": " + e.getMessage());
            warned = true;
        } finally {
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
        }
    }

    void remove(NPC npc) {
        try { Files.deleteIfExists(file(npc.getUUID())); }
        catch (IOException e) { plugin.getLogger().warning("Cannot remove NPC skin profile: " + e.getMessage()); }
    }

    private Path file(UUID id) { return directory.resolve(id + ".properties"); }
}
