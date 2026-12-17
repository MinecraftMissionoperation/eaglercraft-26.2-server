# Mod Compatibility

Audit date: 2026-12-17. Everything below was checked against the files in this repository, not assumed.

## What this server actually is

| Layer | What's installed | Version / protocol |
|---|---|---|
| Browser client | EaglercraftX (served elsewhere, players connect over `wss://`) | **1.8.8** (protocol 47); 1.5.2 through EaglerXRewind; 1.12.2 community builds (max protocol 340 in `eaglerxserver/settings.toml`) |
| Proxy | Velocity 3.5.1 + EaglerXServer 1.1.1, EaglerXRewind 1.0.3, nLogin 10.4.27 | port 25567 (WebSocket + Java) |
| Auth/lobby | NanoLimbo (`limbo/`) | port 25566 |
| Game backend | **Paper 1.21.5-113** (`server/version_history.json`) | protocol 770, Java 25 on the host |
| Version bridge | ViaVersion 5.12.1, ViaBackwards 5.12.1, ViaRewind 4.2.0 | translates 1.21.5 to 1.8 |
| Custom code | `anime-spawner/`, `unsafe-enchants/` (Gradle, Paper API 1.21.5) | Bukkit/Paper plugins |

The "26.2" in the repo name is the goal. The running backend is 1.21.5.

## The hard limits

1. **No mod loader.** Paper loads Bukkit/Paper plugins and datapacks. Fabric, Forge and NeoForge mods won't load. Lithium, Create, the Aether and the rest are all mods for those loaders.
2. **The browser client is a fixed 1.8.8 build.** EaglercraftX is Minecraft 1.8.8 compiled to JavaScript/WebGL with TeaVM. It has no mod loader and no registry sync. It knows only the 1.8 blocks, items, entities, particles, sounds and the three dimension types (overworld, nether, end).
3. **Every newer feature is downgraded.** ViaBackwards/ViaRewind turn 1.9–1.21 blocks, items and entities into the nearest 1.8 equivalent, or drop them. For example, deepslate shows as stone, and display entities don't show at all.
4. **No custom models, so no CustomModelData.** 1.8 resource packs can retexture existing things (for example every carrot-on-a-stick, or a named mob). They can't add new item models per NBT, new block models, new entity models or new sounds.
5. **What 1.8 players can see:**
   - Server-generated terrain (any shape, any block from the 1.8 palette after mapping).
   - Player-skin NPCs. Skins work fully, which makes them the best "custom character" in this stack.
   - Armor stands with poses: 1.8 has armor stand rotation per body part. This is the only way to make animated multi-part models.
   - Chests and GUIs, scoreboards, boss bars (1.8 can show one via a wither, translated by Via), titles, chat and particles from the 1.8 set.
6. **Forking the client is out of scope.** Real custom content would mean modifying and recompiling the Eaglercraft client, which isn't in this repo. Changing and redistributing a Minecraft client derived from Mojang code is a legal and licensing problem. It's also a separate multi-month project.

So "install the mod" isn't possible for any item on the requested list. Each one gets one of these outcomes:

- **datapack**: runs on Paper unchanged, and players see it in the browser.
- **plugin**: an existing Paper plugin does the same job.
- **original**: something we build as a Paper plugin, using only vanilla 1.8-renderable things.
- **no**: it depends on new client rendering and can't be reproduced in any useful way.

## Compatibility matrix

Legend: ✅ works, ⚠️ works with limits, ❌ doesn't work. "Versions" lists only what affects this server. Exact version ranges of mods that can't load here weren't checked, because they don't matter.

### Performance

| Mod | Official source | Versions | Loader | Server | Browser client | Dependencies | Status | Known issues / equivalent |
|---|---|---|---|---|---|---|---|---|
| Lithium | modrinth.com/mod/lithium | n/a | Fabric, NeoForge | ❌ | n/a | — | Not possible | Paper already includes its own tick/collision/AI optimizations |
| FerriteCore | modrinth.com/mod/ferrite-core | n/a | Fabric, Forge, NeoForge | ❌ | n/a | — | Not possible | Memory gains come from JVM heap sizing (see benchmarks) |
| ModernFix | modrinth.com/mod/modernfix | n/a | Fabric, Forge, NeoForge | ❌ | n/a | — | Not possible | Mostly fixes modded-pack load time, which doesn't apply here |
| spark | spark.lucko.me | bundled in Paper 1.21.5 | Paper (bundled) | ✅ | n/a | — | **Installed** (`/spark`) | Used for benchmarks |
| Chunky | modrinth.com/plugin/chunky (pop4959) | has Paper builds; check one lists 1.21.5 before installing | Paper/Bukkit too | ✅ | n/a | — | **Recommended, not yet downloaded** | Pre-generating terrain removes the generation spikes when players explore |
| Clumps | modrinth.com/mod/clumps | n/a | Fabric, Forge, NeoForge | ❌ | n/a | — | Equivalent built in | Paper merges XP orbs and items (`merge-radius`, `xp-orb-groups-per-area`) |
| C2ME | modrinth.com/mod/c2me-fabric | n/a | Fabric | ❌ | n/a | — | Equivalent built in | Paper's Moonrise chunk system already generates and loads chunks in parallel |
| Krypton | modrinth.com/mod/krypton | n/a | Fabric | ❌ | n/a | — | Equivalent built in | Velocity (same author) already uses native libdeflate and OpenSSL; the log confirms it |
| Noisium | modrinth.com/mod/noisium | n/a | Fabric, NeoForge | ❌ | n/a | — | Not possible | Use Chunky pre-generation instead |
| Alternate Current | modrinth.com/mod/alternate-current | n/a | Fabric | ⚠️ | n/a | — | **Enabled** | Paper ships it: `redstone-implementation: ALTERNATE_CURRENT` (set in this audit) |
| AI Improvements | modrinth.com/mod/ai-improvements | n/a | Forge/Fabric | ❌ | n/a | — | Not possible | Paper `tick-rates` and `entity-activation-range` in `spigot.yml` do the same job |

### Survival content

| Mod | Official source | Loader | Server | Browser client | Status | Known issues / equivalent |
|---|---|---|---|---|---|---|
| Terralith | modrinth.com/datapack/terralith | **datapack** and Fabric/NeoForge | ✅ | ⚠️ | Candidate (datapack) | Terrain shows correctly. Biome names and colors show as the mapped vanilla biome, and 1.13+ blocks are downgraded. Only new chunks change, so it's best on a new world. Needs a 1.21.5-matching release |
| Tectonic | modrinth.com/datapack/tectonic | **datapack** and mod | ✅ | ⚠️ | Candidate (datapack) | Same as Terralith. The two can be combined |
| Biomes O' Plenty | curseforge / Glitchfiend GitHub | Forge, Fabric, NeoForge | ❌ | ❌ | No | Adds blocks, which the client can't render. Terralith covers the biome variety |
| YUNG's Better Structures (series) | modrinth.com/user/YUNGNICKYOUNG | Fabric, Forge, NeoForge | ❌ | — | Original/datapack | Structure datapacks (vanilla blocks only) are the route. Each one gets vetted separately |
| When Dungeons Arise | curseforge (Aureljz) | Forge, Fabric | ❌ | — | Original/datapack | Same: datapack structures |
| Alex's Mobs / Naturalist | curseforge / modrinth | Forge, Fabric | ❌ | ❌ | Original (limited) | New entity models are impossible. We can add renamed, re-equipped, re-behaved vanilla mobs (e.g. a "Bog Lurker" zombie variant) |
| Farmer's Delight | modrinth.com/mod/farmers-delight | Forge, Fabric, NeoForge | ❌ | ❌ | Original | Cooking recipes that make named vanilla food items with custom effects, done as a plugin |
| Better Combat | modrinth.com/mod/better-combat | Fabric, Forge | ❌ | ❌ | Original (partial) | Server-side combos, weapon classes and sweep rules work. The client swing animations can't change |
| Waystones | modrinth.com/mod/waystones | Fabric, Forge, NeoForge | ❌ | — | Plugin/original | Lodestone (shown as a mapped block) + GUI teleport menu |
| Sophisticated Backpacks | modrinth.com | Forge, NeoForge | ❌ | — | Plugin/original | Backpack as a named item that opens a chest GUI. Works fully in 1.8 |
| Lootr | modrinth.com/mod/lootr | Forge, Fabric, NeoForge | ❌ | — | Plugin | Per-player loot chests are pure server logic. Paper plugins of this type exist; vet one before installing |
| Create | modrinth.com/mod/create | Forge, NeoForge, Fabric | ❌ | ❌ | No | Its rotating contraptions need client rendering |
| Iron's Spells 'n Spellbooks | curseforge | Forge, NeoForge | ❌ | ❌ | Original (partial) | Spells built from 1.8 particles, sounds and potion effects, with a book GUI |
| Apotheosis | curseforge | Forge, NeoForge | ❌ | — | Original | Affixes and rarities shown in item lore and attributes. Works in 1.8 |
| Better Archaeology | curseforge | Forge, Fabric | ❌ | ❌ | No | Archaeology doesn't exist in the 1.8 client; brushes and suspicious sand get downgraded |

### Dimensions

| Mod | Loader | Server | Browser client | Status | Equivalent |
|---|---|---|---|---|---|
| The Aether, Twilight Forest, Bumblezone, Undergarden, Blue Skies, Deeper and Darker | Forge/NeoForge/Fabric | ❌ | ❌ | Original only | Datapack dimensions with custom noise and structures. The client renders each one with the overworld, nether or end sky and fog. Bosses are vanilla 1.8 entity types with custom stats, gear, AI and boss bars. Portals are server-detected frames. New blocks, fog colors and sky textures aren't possible |

### Animation and NPCs

| Mod | Loader | Server | Browser client | Status | Equivalent |
|---|---|---|---|---|---|
| GeckoLib | Fabric/Forge/NeoForge, client library | ❌ | ❌ | No | Armor stand rigs: a bone hierarchy with interpolated keyframes on the server, sent as 1.8 armor stand pose packets. It works but costs packets; allow few rigs per player and only boss-level use |
| NpcPlugin (Eisi05) | Paper | ✅ | ✅ | **Installed** 3.6.4 | Player-skin NPCs with path and wander goals. This is the base for the anime NPC and companion system |
| AnimeSpawner (this repo) | Paper | ✅ | ✅ | **Installed** | `/anime100`. 100 wandering player NPCs are expensive, see benchmarks |

## Installed plugin notes

- **Crash on 2026-11-30**: `ConcurrentModificationException` in Paper's lifecycle event runner during world load. A plugin registered a lifecycle handler while those handlers were running. It hasn't happened again since, but if it does, check NpcPlugin-Paper first (the only Paper plugin with the newer loader).
- **Upgrading to 26.2**: every backend plugin (NpcPlugin, LuckyBlocksPlus, AmbientEvents, Via*) and both custom plugins would need builds for the new Paper version. Browser players stay on the 1.8 client either way; ViaBackwards has to support the new backend version.
