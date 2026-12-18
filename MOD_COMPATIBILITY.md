# Mod Compatibility

Last updated: 2026-12-18. Everything below was checked against the files in this repository and against a test copy of the full stack running in Docker, not assumed.

## What this server actually is

| Layer | What's installed | Version / protocol |
|---|---|---|
| Browser clients | Players connect over `wss://` to port 25567. EaglercraftX **1.8.8** (protocol 47); 1.5.2 through EaglerXRewind; 1.12.2 community builds; and **26.2 / 26.3 builds** (see below) | v3–v5 Eagler handshake. `max_minecraft_protocol = 340`, but `max_minecraft_protocol_v5 = -1` (any) |
| Proxy | Velocity 3.5.1 + EaglerXServer 1.1.1, EaglerXRewind 1.0.3, nLogin 10.4.27 | port 25567 (WebSocket + Java) |
| Auth/lobby | NanoLimbo (`limbo/`) | port 25566 |
| Survival backend (`server/`) | Paper 1.21.5-113 + ViaVersion/ViaBackwards/ViaRewind | port 25565, protocol 770. Unchanged world |
| **Modded backend (`modded/`, new)** | **Paper 26.2-135** + Via 5.13.2 / ViaRewind 4.2.1, Chunky, NpcPlugin, **SurvivalPlus** (this repo) | port 25568, protocol 776, Java 25. Join with `/server modded` |
| Custom code | `survival-plus/` (new), `anime-spawner/`, `unsafe-enchants/` | Gradle, Paper API |

### 26.x browser clients exist

The first audit said only 1.5.2, 1.8.8 and 1.12.2 browser clients exist. That was wrong. Two 26.x web builds were found on the dev machine, outside this repo: an Eaglercraft 26.2 build (`0.4-dev`) and Eagler26 V0.99 (Minecraft 26.3). Both use the EaglerX v3–v5 handshake and require the server to pick their exact Minecraft protocol. EaglerXServer allows any protocol for v5 clients here, so they should be able to join.

The earlier 26.2 browser test verified login, switching to `modded`, terrain and village rendering. The 26.3 build remains unverified end to end. Both builds require a browser-trusted `wss://` endpoint. See `PERFORMANCE_BENCHMARKS.md` for the latest local test scope.

What it means:
- A **26.2 client on the modded backend** gets native 26.2: no Via translation, and modern blocks, items and entities render as normal. Every 1.8 limit below then applies only to 1.8 players.
- A **26.3 client** needs ViaBackwards on the 26.2 backend, and Velocity must know protocol 26.3. Untested.
- **SurvivalPlus is built to the 1.8 limits** on purpose, so the same features work for both client generations.

## The hard limits (1.8.8 clients)

1. **No mod loader.** Paper loads Bukkit/Paper plugins and datapacks. Fabric, Forge and NeoForge mods won't load, and that includes every mod on the original wish list.
2. **The 1.8.8 client is a fixed build.** It knows only the 1.8 blocks, items, entities, particles, sounds and the three dimension types (overworld, nether, end).
3. **Every newer feature is downgraded** by ViaBackwards/ViaRewind to the nearest 1.8 equivalent, or dropped. For example, deepslate shows as stone, and display entities don't show at all.
4. **No custom models, so no CustomModelData.** 1.8 resource packs can retexture existing things, but they can't add models per NBT.
5. **What 1.8 players can see:**
   - server-generated terrain
   - player-skin NPCs
   - armor stands with per-part poses, which are the only way to make animated multi-part models
   - chest GUIs (titles up to 32 characters), boss bars (emulated by Via), titles, action bar, clickable chat
   - 1.8 particles and sounds
6. **Forking the client is out of scope** for this repo, for legal and size reasons.

## Compatibility matrix

Legend: ✅ works, ⚠️ works with limits, ❌ doesn't work. Status says what this repo does about each one.

### Performance

| Mod | Official source | Loader | Server | Status | Known issues / equivalent |
|---|---|---|---|---|---|
| Lithium, FerriteCore, ModernFix, C2ME, Krypton, Noisium, Clumps, AI Improvements | Modrinth | Fabric/Forge/NeoForge | ❌ | Not possible | Paper has its own versions of these: Moonrise chunk system, entity activation range, item and XP merging, Velocity's native compression |
| spark | spark.lucko.me | bundled in Paper | ✅ | **Bundled** (`/spark`; 1.10.180 in 26.2) | Replies arrive asynchronously, so use it in game, not over RCON |
| Chunky | modrinth.com/plugin/chunky | Paper | ✅ | **Installed 1.5.120** on `modded` (GPL-3.0) | Pre-generation, see benchmarks |
| Alternate Current | built into Paper | — | ✅ | **Enabled** on both backends | `redstone-implementation: ALTERNATE_CURRENT` |

Paper tuning applied to both backends (details in `PERFORMANCE_BENCHMARKS.md`):
- entity save limits for projectiles and XP orbs
- faster despawn of junk items
- item and XP merging, entity activation ranges
- collision cap, auto-save pacing
- network compression off behind the local proxy

### World generation (datapacks on `modded`)

All are pinned with hashes in `content.lock.json` and downloaded by `fetch_content.py` from Modrinth. They aren't committed, because several licenses forbid redistribution.

| Pack | Version | License | Status | Notes |
|---|---|---|---|---|
| Terralith | 2.6.4 (26.2) | Stardust Labs (no redistribution) | ✅ | |
| Tectonic → **Terratonic** | 3.0.27 | MIT | ✅ | With Terralith, the Tectonic author's instructions require Terratonic in place of Tectonic, loaded **after** Terralith |
| Incendium | 5.5.1 (26.2) | Stardust Labs | ⚠️ | **Alpha** build. Nether structures locate correctly |
| Nullscape | 1.2.20 (26.2) | Stardust Labs | ✅ | End terrain |
| Structory | 1.3.17 | Stardust Labs | ✅ | |
| Dungeons and Taverns | 5.3.2 | All Rights Reserved | ✅ | |
| Explorify | 1.6.6 | All Rights Reserved | ✅ | |
| Towns and Towers | 26.x datapack | CC-BY-NC-SA-4.0 | ✅ | **Must load before Terralith.** It uses `replace: true` on village/outpost biome tags, which otherwise wipes Terralith's villages |

How compatibility was checked:
- Every `pack.mcmeta` targets pack format 107 (26.2).
- A file-overlap scan found only the intended Terralith/Terratonic overlaps and merging tags.
- After load, `/datapack list` showed the order above.
- `/locate` found:
  - overworld: vanilla, Terralith, Explorify, Structory, Dungeons and Taverns, and Towns and Towers structures
  - nether: Incendium's Forbidden Castle
  - end: Nullscape's Rift

Other packs and mods considered:
- **Not available:** Towns and Towers has no 1.21.5 datapack, which is one reason the new backend is 26.2.
- **Biomes O' Plenty:** no, it adds blocks.
- **YUNG's** and **When Dungeons Arise:** mods only. Dungeons and Taverns, Explorify and Structory cover structures.

### Survival content (SurvivalPlus, original plugin)

| Requested (mod it's inspired by) | Implemented as | 1.8 notes |
|---|---|---|
| Custom enchantments (Apotheosis) | 8 rune enchants applied in an anvil: Lifesteal, Frostbite, Thunderstrike, Telekinesis, Explosive, Swiftness, Vitality, Wisdom | Shown as lore lines |
| Legendary weapons and armor | 8 legendaries with abilities, forged from realm essence or dropped by bosses | Netherite shows as diamond on 1.8 |
| Magic and spells (Iron's Spells) | Arcane wand with 6 spells, a mana bar and Magic skill unlocks | Particles, sounds and potion effects only |
| Skill trees and player abilities | 6 skills × 3-perk trees (vein miner, berserk, double jump…) | |
| Backpacks (Sophisticated Backpacks) | 27- and 54-slot backpacks, contents stored per item UID | |
| Waystones | Lodestone waystones with an attune and teleport GUI | Lodestone maps to a 1.8 block |
| Custom fishing | Rare and realm fish, treasure crates, coin pouches | |
| Expanded farming (Farmer's Delight) | Right-click harvest and replant, 6 meals with effects | |
| Shops and economy | Coins, `/sell`, `/pay`, player `/market`, villager shops | |
| Quests and achievements | Daily quests, 14 achievements, a villager story chain | |
| Custom loot (Lootr-like extras) | Extra chest and mob loot | Not per-player chests |
| Pets and mounts | 4 pets with buffs, horse and skeleton-horse whistles | |
| Boss raids | War Horn: 3 waves + Warlord Grakk | |
| Random world events | Meteor showers, blood moon, treasure goblin | |
| Custom recipes | Shaped and shapeless recipes using only 1.8-recognisable ingredients | |

### Themed worlds (dimensions)

The Aether, Twilight Forest and the rest are mods (❌). Instead, SurvivalPlus creates **7 realm worlds** with its own terrain generator:

| Realm | Sky the client draws | Terrain |
|---|---|---|
| Enchanted Forest | overworld | flower-forest hills, fairy rings, giant mushrooms |
| Frozen Wilds | overworld | snow and ice hills, ice spikes |
| Desert Ruins | overworld (fixed noon) | dunes, ruined pillars |
| Skylands (floating islands) | overworld | floating islands |
| Volcanic Wastes | nether | netherrack hills, lava sea, volcanoes |
| Underground Kingdom | overworld (fixed night) | cavern world with lamp posts |
| Corrupted Realm | end | end-sky islands with corrupted crystal spires |

How the realms work:
- You enter with a crafted key, and each key needs the previous realm's boss essence.
- The arrival point is always a safe platform.
- Every realm has shrines with vanilla loot tables, plus themed mob variants.
- **To verify in the browser:** that ViaRewind handles teleports between worlds of the same environment for 1.8 players.

### Custom mobs, models and animation

| Plugin / mod | Official source | Licence / price | 1.8 browser | Decision |
|---|---|---|---|---|
| [GeckoLib](https://www.geckolib.org/guides/how-to-install-geckolib/) | Forge, NeoForge, Fabric library | See project | ❌ | The original rig engine implements comparable keyframes |
| [ModelEngine](https://wiki.mythiccraft.io/modelengine/Modeling/Importing-a-Model) | MythicCraft | Commercial | ❌ display/resource-pack models | Generates a pack that must be hosted and sent separately. 26.2 browser rendering unverified |
| [BetterModel](https://modrinth.com/plugin/BetterModel) | Paper and other platforms, 26.2 listed | MIT | ❌ display entities | Uses item-display packets and generated packs. 26.2 browser rendering unverified |
| [ItemsAdder](https://www.spigotmc.org/resources/73355/) | Spigot, 26.2 listed | Commercial distribution | ❌ custom models | No integration installed. Browser pack support unverified |
| [Oraxen](https://docs.oraxen.com/) | Paper, 26.2 listed in [releases](https://github.com/oraxen/Oraxen/releases) | See project distribution terms | ❌ custom models | No integration installed. Browser pack support unverified |
| [MythicMobs](https://modrinth.com/plugin/mythicmobs?loader=paper) | Paper, 26.2 listed | All rights reserved | ⚠️ server-side mobs use vanilla entities | Bosses are built in |
| EliteMobs | MagmaGuy | free | ⚠️ same | Not needed: elites are built in |
| [Citizens](https://github.com/CitizensDev/Citizens2) | Bukkit NPC API, 26.2 source present | See project license | ⚠️ | Redundant with NpcPlugin. Browser skins would still need testing |
| **Armor-stand rig engine (original)** | `survival-plus/.../anim/Rig.java` | this repo | ✅ | **Implemented**: bone hierarchy, eased keyframes, cross-fades. Used for boss crowns, wings, branches and orbiting shards |

Bosses (8):
- Grove Warden, Frost Monarch, Sand Pharaoh, Tempest Seraph, Inferno Titan, the Deep King, the Void Sovereign, and Warlord Grakk (raid).
- Each has 3 phases, telegraphed attacks (an action-bar warning, particles and sound, then the attack 1.25 s later), a boss bar, essence and legendary loot, and coins for everyone who damaged it.
- Summoned with a sigil inside the matching realm, or by `/spboss` for admins.

### NPCs and companions

| Item | Status |
|---|---|
| NpcPlugin (Eisi05) 3.6.4 | **Installed** on both backends (MIT) |
| AnimeSpawner (this repo) | Installed on `server` |
| **Sakura Village (SurvivalPlus)** | 7 original characters with original generated skins (`tools/gen_skins.py`, 2 outfits each). Skins are signed through MineSkin once and cached |

What the village includes:
- Dialogue trees with clickable chat, which only works near the character.
- Friendship from 0 to 1000 in 5 tiers, from gifts and a daily chat.
- A main story chain plus side quests, and villager shops with a friend discount.
- Characters are defined in `characters.yml`, so they can be edited without code.
- The village is built once in a plains biome near spawn (`/village`).
- Optional scenes and requests in `village-scenes.yml` extend the existing characters. Original dialogue and quest IDs take precedence. Scene requests use their own `scene_` IDs and share the one-active-request-per-character limit. Set `enabled: false` to disable them.
- `/factions` shows standing with five village groups. Completed regular requests count for 5 standing and scene requests for 20. Standing is calculated from existing quest records.

The bundled Velocity plugin includes a signed NPC profile resolver. SurvivalPlus publishes profiles in the shared `velocity/npc-skins/` directory. The proxy verifies signatures and restricts texture URLs before using its existing cache. See `proxy-npc-skins/README.md` for deployment and testing. The resolver passed offline tests and the server published seven profiles during an isolated restart test. Visual confirmation on a browser client remains open.

Companions:
- Recruit a companion at 500 friendship.
- They follow you, attack hostile mobs near you, and give a support buff.
- They have 5 gear slots and an 18-slot bag, stored per player.
- You can swap their outfit.
- If knocked out, they're away for 5 minutes.
- Companion lines can be edited in `characters.yml`. Sora can give directions to the nearest previously attuned waystone in the current world, or to world spawn when none is available. Use the gear menu or `/companion guide`.

All character designs and dialogue are non-explicit.

### Additional projects reviewed

| Project | Assessment |
|---|---|
| [CoreProtect](https://modrinth.com/plugin/coreprotect/version/24.1) | Its release lists Paper 26.2 and the Artistic-2.0 license. Optional administrative logging. Test storage and interaction with custom blocks before deployment |
| [BlazeandCave's Advancements Pack](https://modrinth.com/datapack/blazeandcaves-advancements-pack/version/1.21) | Its 26.2 release adds many advancements and is all rights reserved. It overlaps SurvivalPlus achievements. Test function behavior and load impact in a separate world before adoption |

No additional plugin or pack from this review was installed. The existing pinned packs remain unchanged. A plugin's advertised server support does not establish Eaglercraft rendering support.

## Installed plugin notes

- **Crash on 2026-11-30** (survival backend): `ConcurrentModificationException` in Paper's lifecycle event runner during world load. It hasn't happened again.
- **JVM crash in testing, 2026-12-18** (modded backend): a SIGSEGV while a Chunky command class was linking, right after `jcmd VM.log` had attached to the live JVM. Chunky commands ran fine on a fresh JVM, so don't attach `jcmd` to a production server. GC pauses are now logged to `logs/gc.log` instead.
- Paper 26.2 builds are marked "unsupported" upstream since 2026-11-03. That's still the newest Paper line with every datapack above.
