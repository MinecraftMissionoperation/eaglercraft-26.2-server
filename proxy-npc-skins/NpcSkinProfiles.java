/* SurvivalPlus integration for EaglerXServer 1.1.1. See README.md. */
package net.lax1dude.eaglercraft.backend.server.base.skins;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.lax1dude.eaglercraft.backend.server.api.skins.EnumSkinModel;
import net.lax1dude.eaglercraft.backend.server.api.skins.IEaglerPlayerSkin;
import net.lax1dude.eaglercraft.backend.server.api.skins.ISkinService;
import net.lax1dude.eaglercraft.backend.server.base.skins.type.MissingSkin;

import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Only locally registered, signed profiles may bypass the normal missing-player lookup. */
final class NpcSkinProfiles {
    private static final Path DIRECTORY = Path.of(System.getProperty("eagler.npcSkinDirectory", "npc-skins"));
    private static final Pattern TEXTURE = Pattern.compile("https?://textures\\.minecraft\\.net/texture/[a-f0-9]{64}");
    private static final List<PublicKey> KEYS = loadKeys();
    private static final ConcurrentHashMap<UUID, Profile> PROFILES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CompletableFuture<IEaglerPlayerSkin>> SKINS = new ConcurrentHashMap<>();

    private record Profile(long modified, long size, String url, EnumSkinModel model) {}

    private static List<PublicKey> loadKeys() {
        try (InputStream in = NpcSkinProfiles.class.getResourceAsStream("/survivalplus-profile-keys.json")) {
            if (in == null) return List.of();
            JsonObject json = new JsonParser().parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            List<PublicKey> keys = new ArrayList<>();
            for (var key : json.getAsJsonArray("profilePropertyKeys")) {
                byte[] der = Base64.getDecoder().decode(key.getAsJsonObject().get("publicKey").getAsString());
                keys.add(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der)));
            }
            return List.copyOf(keys);
        } catch (Exception e) {
            return List.of();
        }
    }

    private static boolean valid(String value, String signature) throws Exception {
        byte[] bytes = Base64.getDecoder().decode(signature);
        for (PublicKey key : KEYS) {
            Signature verifier = Signature.getInstance("SHA1withRSA");
            verifier.initVerify(key);
            verifier.update(value.getBytes(StandardCharsets.UTF_8));
            if (verifier.verify(bytes)) return true;
        }
        return false;
    }

    private static Profile profile(UUID id) {
        Path file = DIRECTORY.resolve(id + ".properties");
        try {
            BasicFileAttributes attr = Files.readAttributes(file, BasicFileAttributes.class);
            if (!attr.isRegularFile() || attr.size() > 16384) return null;
            long modified = attr.lastModifiedTime().toMillis();
            Profile cached = PROFILES.get(id);
            if (cached != null && cached.modified == modified && cached.size == attr.size()) return cached;
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(file)) { props.load(in); }
            String value = props.getProperty("value", "");
            String signature = props.getProperty("signature", "");
            if (value.length() > 12000 || !valid(value, signature)) return null;
            JsonObject textures = new JsonParser().parse(new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("textures").getAsJsonObject("SKIN");
            String url = textures.get("url").getAsString();
            if (!TEXTURE.matcher(url).matches()) return null;
            boolean slim = textures.has("metadata") && textures.getAsJsonObject("metadata").has("model")
                    && "slim".equals(textures.getAsJsonObject("metadata").get("model").getAsString());
            Profile result = new Profile(modified, attr.size(), "https://" + url.substring(url.indexOf("://") + 3),
                    slim ? EnumSkinModel.ALEX : EnumSkinModel.STEVE);
            if (PROFILES.size() >= 512) PROFILES.clear();
            PROFILES.put(id, result);
            return result;
        } catch (Exception e) {
            PROFILES.remove(id);
            return null;
        }
    }

    /** Returns false for ordinary players, missing files and invalid profiles. */
    static boolean resolve(UUID id, ISkinService<?> service, Consumer<IEaglerPlayerSkin> callback) {
        Profile profile = profile(id);
        if (profile == null || !service.isSkinDownloadEnabled()) return false;
        String key = profile.model + ":" + profile.url;
        if (SKINS.size() >= 512) SKINS.clear();
        CompletableFuture<IEaglerPlayerSkin> created = new CompletableFuture<>();
        CompletableFuture<IEaglerPlayerSkin> future = SKINS.putIfAbsent(key, created);
        if (future == null) {
            future = created;
            try {
                service.loadCacheSkinFromURL(profile.url, profile.model, created::complete);
            } catch (RuntimeException e) {
                created.complete(MissingSkin.forPlayerUUID(id));
            }
            created.whenComplete((skin, error) -> {
                if (error != null || skin == null || !skin.isSuccess()) SKINS.remove(key, created);
            });
        }
        future.thenAccept(skin -> callback.accept(skin != null && skin.isSuccess() ? skin : MissingSkin.forPlayerUUID(id)));
        return true;
    }
}
