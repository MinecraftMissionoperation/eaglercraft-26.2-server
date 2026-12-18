# Development Roadmap

The ground rule: a feature only counts as done once someone has used it from a browser client. A Paper server that starts isn't proof. See `MOD_COMPATIBILITY.md` for why each item lives here and not in a mod.

The checked implementation milestones below record code and server-side work. Browser acceptance remains open in the checklist.

Work happens on the `modded-survival` branch. The original survival world (`server/`) isn't touched: everything new runs on the separate `modded` backend (`/server modded`). A backup of the original worlds was made before any change (`backups/`, gitignored).

## Done

- [x] **Phase 1** – repository audit and compatibility matrix
- [x] **Phase 2** – performance:
  - heap auto-sized from RAM and cgroup (`PAPER_MEMORY` overrides it), full G1 flag set, GC pause log
  - Paper and Spigot tuning on both backends
  - Chunky installed
  - benchmarks in `PERFORMANCE_BENCHMARKS.md`
- [x] **Phase 3a** – world generation: a new Paper 26.2 `modded` backend with 8 datapacks.
  - Checked for conflicts, and the load order is fixed.
  - Downloaded and hash-checked by `fetch_content.py` from `content.lock.json`.
- [x] **Phase 3b** – SurvivalPlus gameplay:
  - enchant runes, legendaries, magic, skills
  - backpacks, waystones, fishing, farming
  - economy and market, quests and achievements, loot
  - pets and mounts, recipes, world events, elite and realm mobs
- [x] **Phase 4** – 7 realm worlds with their own terrain generator, keys, shrines, mob variants and bosses
- [x] **Phase 5** – armor-stand rig engine (`anim/Rig.java`), with unit tests for the interpolation. 8 bosses with phases, telegraphed attacks, rigs and loot
- [x] **Phase 6** – Sakura Village:
  - 7 characters with original skins, dialogue, friendship, gifts, a story chain and shops
  - recruitable companions with combat, support buffs, gear and outfits
- [x] **Server-side test:** the plugin loads on Paper 26.2 with no errors, the village builds, and all 14 skins get signed (Docker copy of the full stack)
- [x] **NPC skin integration:** publish signed profiles to the Velocity resolver, validate the Mojang signature and texture host, and reuse the proxy cache. Offline tests and an isolated Paper restart passed. Browser rendering remains to be checked.
- [x] **Menu and dialogue fixes:** protect companion menu decorations, check friendship on dialogue branches, and defer inventory actions until after the click event. Waystone menus now support pages and refund the level when travel fails.
- [x] **Village expansion:** add optional character scenes and independent requests, faction standing, companion lines, Sora's directions, and companion recovery. Existing character files and player records are preserved.
- [x] **Disposable runtime checks:** validate 70 custom item round trips, six recipes, skill levels and one chunk in each of seven realms before and after restart. See `PERFORMANCE_BENCHMARKS.md`.
- [x] **Model and plugin research:** review the official project sources in `MOD_COMPATIBILITY.md`. Browser resource-pack and display rendering still need direct testing.

## Next, in order

1. [ ] **Browser test in a real Eaglercraft client** (the local 26.2 client reaches the multiplayer menu, but needs a browser-trusted `wss://` endpoint). See `PERFORMANCE_BENCHMARKS.md` for prior results. The remaining checklist, for both a 1.8.8 and a 26.2 client:
   - [ ] log in through nLogin, then `/server modded`; terrain and datapack structures render
   - [ ] the villagers' skins show; dialogue buttons, shop GUI, `/friends`, recruiting a companion and its gear menu work
   - [ ] `/skills`, `/quests`, `/market`, backpack and waystone GUIs, an anvil rune, wand spells (action-bar mana)
   - [ ] `/realm tp <realm>` (admin) into each of the 7 realms: sky, terrain, return with the key
   - [ ] `/spboss grove_warden`: boss bar, rig animation, telegraphs, loot; then a raid with `war_horn`
   - [ ] switching `survival` ↔ `modded` keeps inventories separate and doesn't disconnect
2. [ ] **Fix what the browser test finds**, especially ViaRewind cross-world teleports and NPC skin rendering for both client versions
3. [ ] **Real-host benchmark** on Codespaces with players online (`/spark profiler`). Pre-generate the modded world (`/chunky radius 3000`) and set a world border
4. [ ] **26.2 client track:** evaluate display-entity models, resource packs and custom items in the actual client. Record supported features before adding model dependencies.
5. [ ] **Balance pass** on coin income, boss health and drop rates after real play
6. [ ] **Further expansion:** develop and test additional story arcs, faction requests, structures and encounters. Verify model and animation compatibility before adopting external plugins.

## Not planned

New blocks, items or entity models for 1.8 clients, GeckoLib, Create, and new sky or fog rendering. These need a client fork.
