package net.lax1dude.eaglercraft.backend.server.base.skins;

import net.lax1dude.eaglercraft.backend.server.api.skins.IEaglerPlayerSkin;
import net.lax1dude.eaglercraft.backend.server.api.skins.ISkinService;
import net.lax1dude.eaglercraft.backend.server.base.skins.type.MissingSkin;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Runs against a local signed profile fixture without making network requests. */
public final class NpcSkinProfilesTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(System.getProperty("eagler.npcSkinDirectory"));
        Path fixture = dir.resolve("fixture.properties");
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), bad = UUID.randomUUID();
        Path firstFile = dir.resolve(first + ".properties");
        Files.copy(fixture, firstFile, StandardCopyOption.REPLACE_EXISTING);
        Files.copy(fixture, dir.resolve(second + ".properties"));
        Files.writeString(dir.resolve(bad + ".properties"), "value=YWJj\nsignature=YWJj\n");

        AtomicInteger requests = new AtomicInteger(), responses = new AtomicInteger();
        AtomicReference<Consumer<IEaglerPlayerSkin>> pending = new AtomicReference<>();
        IEaglerPlayerSkin skin = (IEaglerPlayerSkin) Proxy.newProxyInstance(
                NpcSkinProfilesTest.class.getClassLoader(), new Class<?>[]{IEaglerPlayerSkin.class},
                (proxy, method, values) -> method.getName().equals("isSuccess") ? true : null);
        ISkinService<?> service = (ISkinService<?>) Proxy.newProxyInstance(
                NpcSkinProfilesTest.class.getClassLoader(), new Class<?>[]{ISkinService.class},
                (proxy, method, values) -> {
                    if (method.getName().equals("isSkinDownloadEnabled")) return true;
                    if (method.getName().equals("loadCacheSkinFromURL")) {
                        check(((String) values[0]).matches("https://textures\\.minecraft\\.net/texture/[a-f0-9]{64}"), "URL allowlist");
                        requests.incrementAndGet();
                        pending.set((Consumer<IEaglerPlayerSkin>) values[2]);
                        return null;
                    }
                    throw new AssertionError(method.getName());
                });
        Consumer<IEaglerPlayerSkin> received = result -> {
            check(result == skin, "Unexpected skin");
            responses.incrementAndGet();
        };
        check(!NpcSkinProfiles.resolve(UUID.randomUUID(), service, received), "Missing profile");
        check(!NpcSkinProfiles.resolve(bad, service, received), "Invalid signature");
        check(NpcSkinProfiles.resolve(first, service, received), "Signed profile");
        check(NpcSkinProfiles.resolve(second, service, received), "Second signed profile");
        check(requests.get() == 1 && responses.get() == 0, "Concurrent requests coalesce");
        pending.get().accept(skin);
        check(responses.get() == 2, "Both callers receive the skin");
        check(NpcSkinProfiles.resolve(first, service, received), "Cached profile");
        check(requests.get() == 1 && responses.get() == 3, "Successful result is cached");
        Files.delete(firstFile);
        check(!NpcSkinProfiles.resolve(first, service, received), "Removed profile no longer resolves");
        int profiles = 0;
        try (var files = Files.list(dir)) {
            for (Path signed : files.filter(p -> p.getFileName().toString().startsWith("fixture-")).toList()) {
                UUID id = UUID.randomUUID();
                Files.copy(signed, dir.resolve(id + ".properties"));
                int previousRequests = requests.get(), previousResponses = responses.get();
                check(NpcSkinProfiles.resolve(id, service, received), "Fixture signature");
                if (requests.get() > previousRequests) pending.get().accept(skin);
                check(responses.get() == previousResponses + 1, "Fixture response");
                profiles++;
            }
        }
        check(profiles > 0, "No fixtures tested");
        System.out.println("NPC profile validation and cache tests passed for " + profiles + " signed profiles");
    }
}
