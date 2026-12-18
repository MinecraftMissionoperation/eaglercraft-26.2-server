# NPC skins on EaglerXServer

The Velocity plugin uses the upstream EaglerXServer 1.1.1 code at the commit pinned in `build.py`. The small integration in `NpcSkinProfiles.java` handles UUIDs absent from the proxy's connected-player list. Normal player lookups retain the upstream path.

SurvivalPlus publishes a signed profile for each NPC UUID in `velocity/npc-skins/`. The proxy validates the signature against the pinned Mojang profile keys, accepts only `textures.minecraft.net/texture/<64 hex characters>`, and uses the upstream skin cache to download and serve the image. Concurrent requests for the same texture share one result. Invalid, missing, or unavailable profiles fall back to the normal default skin. Browser clients receive normal Eagler skin packets.

The two processes must share the directory. The defaults assume the existing `modded/` and `velocity/` working directories. For separate deployments, configure the same mounted directory with `-Dsurvivalplus.npcSkinDirectory=<path>` on Paper and `-Deagler.npcSkinDirectory=<path>` on Velocity. Give Paper write access and Velocity read access. Keep this directory private to the server processes. NPC files are removed on normal shutdown and recreated on startup. After an abnormal shutdown, unused files can be removed while both processes are stopped.

The bundled `velocity/plugins/EaglerXServer.jar` is the Velocity build of this integration. The original is retained in Git history. The upstream license is in `UPSTREAM-LICENSE`. Keep `download_vanilla_skins_to_clients = true` and `textures.minecraft.net` in the upstream `valid_skin_download_urls` setting. The existing settings already have these values.

## Build and test

Git, Python and Docker are required. The proxy build checks out the pinned official source and builds it with the official Gradle image.

```text
python proxy-npc-skins/build.py
python proxy-npc-skins/test/test_profiles.py <path-to-existing-signed-skin-cache.yml>
```

The first command writes `proxy-npc-skins/build/EaglerXServer-NPC.jar`. Copy it to `velocity/plugins/EaglerXServer.jar` with the servers stopped. Build SurvivalPlus with Java 25 and Gradle, then copy `survival-plus/build/libs/SurvivalPlus.jar` to `modded/plugins/SurvivalPlus.jar`. Both updated JARs are included in this branch.

The profile test uses a signed local fixture and a simulated skin service. It checks every profile, signature rejection, missing profiles, request coalescing, cached results and removal without contacting a texture service. The fixture remains outside Git. The pinned keys came from the [Mojang public keys endpoint](https://api.minecraftservices.com/publickeys). Review and update `profile-keys.json` when Mojang rotates profile property keys.

## Disposable server test

Build the SurvivalPlus and QA JARs with `gradle -p survival-plus test jar qaJar` using Java 25. Run `python fetch_content.py` first if the pinned server dependencies and datapacks have not been fetched. The QA JAR is optional and is loaded only by the disposable test runner. It checks item serialization, recipes, skill levels and a generated chunk in each realm. The following PowerShell commands create a separate container with a read-only workspace mount and a fresh world. Supply an existing signed `skin-cache.yml` from an authorized server. The test does not copy player accounts or existing worlds.

```powershell
docker build -t survivalplus-npc-test:local proxy-npc-skins/test
$workspace = (Get-Location).Path
$cache = (Resolve-Path '<path-to-skin-cache.yml>').Path
docker run -d --name survivalplus-npc-test --memory 2700m --cpus 2 `
  -p 127.0.0.1:25577:25567 --env SURVIVALPLUS_DISPOSABLE_TEST=1 `
  --mount "type=bind,source=$workspace,target=/workspace,readonly" `
  --mount "type=bind,source=$cache,target=/fixtures/skin-cache.yml,readonly" `
  survivalplus-npc-test:local /workspace/proxy-npc-skins/test/start.py
docker logs -f survivalplus-npc-test
```

The test starts NanoLimbo, Velocity and the modded backend. To request a graceful Paper restart after startup, create `/srv/restart-modded` inside this test container. The supervisor saves the world and restarts Paper with the workspace JAR. The local RCON helper can run console commands inside the test container.

```powershell
docker exec survivalplus-npc-test touch /srv/restart-modded
docker exec survivalplus-npc-test python3 /workspace/proxy-npc-skins/test/rcon.py 'tps'
docker stop --time 60 survivalplus-npc-test
```

For browser testing, serve an authorized local client with `test/serve-client.py`. The 26.2 client requires a browser-trusted `wss://` endpoint. `test/tls-forward.py` can forward a supplied certificate and key to the loopback test port. Use a certificate the browser already trusts. `test/ws_smoke.py --ca <certificate>` verifies a local TLS upgrade with an explicitly supplied CA file. Do not bypass browser certificate warnings or commit keys.

See `PERFORMANCE_BENCHMARKS.md` for the recorded test scope and `DEVELOPMENT_ROADMAP.md` for outstanding gameplay checks.
