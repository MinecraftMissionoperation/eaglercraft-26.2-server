# Performance Benchmarks

## Baseline (before 2026-12-17 changes)

Source: every Paper log in `server/logs/` from 2026-10-22 to 2026-12-16. The host was GitHub Codespaces, Linux azure kernel, Java 25. Paper used 1 chunk worker thread, which points to a 2-core machine.

| Metric | Value |
|---|---|
| "Can't keep up" warnings | 223 |
| How far behind, median | 5,105 ms |
| How far behind, 90th percentile | 24,089 ms |
| How far behind, worst | 90,173 ms |
| JVM heap | not set: `java -jar server.jar`, so the JVM default of about 1/4 of RAM |
| view / simulation distance | 10 / 10 |
| Redstone | VANILLA |

Likely causes, ranked: heavy generation of new chunks (lots of creative flying in the command logs), too little heap for GC, a 2-core host, and `/anime100` (100 player NPCs, each with pathfinding).

## Changes (checkpoint "performance pass 1")

| Change | File | Why |
|---|---|---|
| `-Xms4G -Xmx4G` + G1 flags (Aikar subset). Override with the `PAPER_MEMORY` env var. Replaced by auto-sizing in pass 2 | `startup.py` | A fixed, large-enough heap means fewer and shorter GC pauses |
| view-distance 10 → 8, simulation-distance 10 → 6 | `server/server.properties` | Cuts loaded chunks by about 36% and ticked chunks by about 64% |
| `sync-chunk-writes=false` | `server/server.properties` | Chunk saves no longer block the tick thread (Paper's recommendation) |
| `redstone-implementation: ALTERNATE_CURRENT` | `server/config/paper-world-defaults.yml` | Alternate Current, built into Paper |
| `optimize-explosions: true` | same | Caches explosion density calculations; makes TNT and lucky blocks cheaper |

## How to measure "after"

Don't call the changes faster until this has been run on the real host:

1. Start with `python3 startup.py --background`, join from the browser client, and play normally for at least 30 minutes.
2. In game: `/spark tps`, `/spark health` and `/spark profiler start --timeout 300`. Paste the profiler link here.
3. Count again with:
   `zcat -f server/logs/*.gz server/logs/latest.log | grep -oE "Running [0-9]+ms" | grep -oE "[0-9]+" | sort -n | awk '{a[NR]=$1} END{print NR, a[int(NR/2)], a[int(NR*0.9)], a[NR]}'`
   (count, median, p90, max)

## Changes (checkpoint "performance pass 2", 2026-12-17/18)

| Change | File | Why |
|---|---|---|
| Heap auto-sized: (total RAM or cgroup limit − 2 GB) ÷ 2 per Paper backend, clamped to 1–8 GB, `-Xms` = `-Xmx`; `PAPER_MEMORY` still overrides | `startup.py` | The Codespace size can't be read from here, so the server measures it. 8 GB → 2,951 MB each; 16 GB → 7,168 MB; 4 GB → 1,024 MB |
| Full Paper-recommended G1 flag set | `startup.py` | Adds the mixed-GC and RSet settings that the earlier subset was missing |
| GC log `logs/gc.log` (5 × 5 MB, rotated) | `startup.py` | Pause times are now measurable; `jstat` is blocked by `PerfDisableSharedMem` |
| Entity save limits: arrows and XP orbs 16; pearls, fireballs and snowballs 8 | `config/paper-world-defaults.yml` (both backends) | Stops entity-heavy chunks from saving and loading thousands of projectiles |
| `max-entity-collisions: 2`, `max-auto-save-chunks-per-tick: 8`, `prevent-moving-into-unloaded-chunks` | same | Cheaper crowds; spreads out save spikes; no sync loads from fast movement |
| Junk items (cobblestone, dirt, netherrack, gravel, cobbled deepslate) despawn after 15 s | same | Fewer item entities after mining |
| Treasure and villager maps may point to structures that were already found | same | Shortens the structure search, which can freeze the tick for seconds |
| Item merge 2.5, XP merge 3.0; activation ranges animals 16 / monsters 24 / raiders 48 / misc 8; inactive villagers not ticked | `spigot.yml` (both backends) | Clumps-style merging and AI-Improvements-style mob AI savings, using Paper's built-in settings |
| `network-compression-threshold=-1` | `server.properties` (both backends) | The backends sit behind Velocity on localhost; compressing twice wastes CPU |
| Chunky 1.5.120 | `modded/plugins` | Pre-generates terrain so exploring doesn't trigger generation spikes |

## After: modded backend (Paper 26.2 + 8 datapacks + SurvivalPlus)

Measured 2026-12-18 in a Docker copy of the full stack (`--cpus 2 --memory 8g`, about a 2-core Codespace) on Java 25.0.5. All four servers were running, heap 3,072 MB per Paper backend, **no players online**. Benchmark: Chunky pre-generating a square of radius 400 blocks around 0,0 in the Terralith/Terratonic overworld, sampling `/tps` and `/mspt` every 15 s.

| Metric | Value |
|---|---|
| Chunks generated | 2,601 in 5 min 4 s, **8.6 chunks/s** on average (8.7–11.5 when steady) |
| TPS (1-minute) during pre-generation | **19.9–20.0** throughout |
| Tick time, 5 s windows | average 0.3–1.0 ms; worst single tick 35.5 ms (budget: 50 ms) |
| Tick time, idle | 0.3 ms average |
| GC pauses during the run | 119 pauses, average **15.7 ms**, p95 38.3 ms, max **59.2 ms**, 1.9 s total |
| Heap after GC, peak | 1,619 MB of 3,072 MB |
| Startup to "Done" | 31 s (after the first start; the first start prepared the world in 48 s) |
| One-time village build | finishes after "Done" with no watchdog warnings (its chunks load asynchronously) |

What this shows:
- Terrain generation is CPU-bound, at about 9 chunks/s on 2 cores.
- With the tuned heap, GC pauses stay far below the 200 ms target.
- **Pre-generate before opening to players:** `/chunky world world`, `/chunky radius 3000`, `/chunky start` takes about 4 hours on 2 cores (about 141,000 chunks). Then set a world border of the same size.

**Not yet measured:** the same numbers with players online on the real Codespace (use `/spark profiler`), and the original survival backend "after". On the real host, run `zcat -f server/logs/*.gz server/logs/latest.log | grep -c "Can't keep up"` after a week of play and compare with the baseline above.

## Browser test status

The full stack (Velocity + EaglerXServer + nLogin + limbo + both backends) runs in Docker with SurvivalPlus loaded. For the in-browser test, the two 26.x web clients on the dev machine were served from `localhost` and opened in a desktop-app browser pane.

- Both clients load, reach the title screen and accept input.
- **Both always connect with `wss://`**, even for `localhost`, and the 26.2 build's UI has no `ws://` toggle.
- A local TLS forwarder (`localhost:443` → `25567`) was confirmed working: EaglerXServer answers `101 Switching Protocols` through it. But the browser won't trust a self-signed certificate unless the person approves it in the browser.
- The EaglerX proxy logged no connection attempts, so nothing past the WebSocket was tested in the browser yet.
- On Codespaces this doesn't come up, because the forwarded port already has a valid HTTPS certificate (`wss://<codespace>-25567.app.github.dev`). That's the recommended place for the browser test.

### Browser test results (2026-12-18, Eaglercraft 26.2 0.4-dev client, local wss)

- OK: connected over `wss://` through Velocity and EaglerXServer, registered with nLogin, and played on `survival` (1.21.5).
- OK: `/server modded` works. Terralith/Terratonic terrain renders, the SurvivalPlus "First Steps" achievement fires, `/village` teleports, and the village blocks render.
- Fixed: nLogin showed a "proxy setup error" to every player because `check-ack-message` was on while the auth server is NanoLimbo. It's now `false` in `velocity/plugins/nlogin/proxy/config.yml`.
- Problem found in that test: **villager skins showed as default skins on 26.x clients.** The client requested textures by UUID, and the proxy only resolved connected players. The new proxy integration resolves locally published signed NPC profiles. Browser rendering still needs verification.
- Not yet tested in the browser: dialogue, shop and companion GUIs, skills/quests/market GUIs, realms, bosses.

### Isolated NPC integration test (2026-12-18)

The updated proxy and SurvivalPlus were exercised with a fresh Paper world in a disposable Docker stack. The workspace was mounted read-only and the signed skin cache was supplied separately. Seven NPC profile files were published. A graceful Paper restart preserved the village coordinates and signed cache and published seven profiles again. The offline profile tests passed, including signature rejection and request coalescing.

The 26.2 client reached its multiplayer menu. The local WebSocket connection failed before login because the test certificate was not trusted by the browser. A separate TLS client with the supplied local certificate verified a successful WebSocket upgrade. This does not verify NPC rendering or gameplay. A browser-trusted `wss://` endpoint is still needed for the full checklist.

One idle sample after restart, with two container CPU limits and no players online, reported 19.9 TPS and 1.3 ms average tick time over five seconds. The container used about 1.43 GiB of its 2.7 GiB limit. These values are a short sample, not a player-load benchmark. Initial world generation in the constrained container also produced a Paper thread dump during Incendium's forced chunk load at 0,0.

### Runtime smoke tests (2026-12-18)

The disposable QA plugin validated serialization and identity for 70 custom items, six recipes, a skill-level boundary, unique backpack IDs and village content references. It generated and checked the biome of one chunk in each of the seven realms. The village, skin-cache and scene configuration hashes stayed unchanged across a graceful Paper restart, and seven profiles were republished. QA passed on both starts.

The constrained first-generation run also logged three invalid block-attached entity positions. Their origin remains unconfirmed. The smoke test does not exercise player inventory interactions, NPC rendering, combat, multiplayer, or long-duration load. Use the browser checklist and a player-load profiler run to verify those paths.

### Spark and Chunky sample (2026-12-18)

On the final disposable build, Spark's async profiler ran for about 62 seconds while Chunky generated a 128-block-radius square in the overworld. Results were saved locally with `/spark profiler stop --save-to-file`. The temporary profile was removed with the test container.

| Metric | Observation |
|---|---|
| Chunky | 289 chunks in 38 seconds, about 7.6 chunks/s overall and 10.5 chunks/s in steady progress |
| TPS | 20.0 in all three one-minute samples |
| MSPT | Five-second averages of 1.9, 1.0 and 0.3 ms. The one-minute maximum reached 209 ms |
| Container memory | 1.97–1.98 GiB of 2.637 GiB across the three samples |

The sampled server thread was mostly parked between ticks. No SurvivalPlus frames appeared in that thread's sample. This run had no players and cannot establish performance under active NPC, combat or multiplayer load.
