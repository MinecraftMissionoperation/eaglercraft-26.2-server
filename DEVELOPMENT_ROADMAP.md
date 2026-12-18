# Development Roadmap

The ground rule: a feature only counts as done once someone has used it from a browser client. A Paper server that starts isn't proof. See `MOD_COMPATIBILITY.md` for why each item lives here and not in a mod.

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

## Next, in order

1. [ ] **Browser test in a real Eaglercraft client** (blocked, see "Browser test status" in `PERFORMANCE_BENCHMARKS.md`). The checklist, for both a 1.8.8 and a 26.2 client:
   - [ ] log in through nLogin, then `/server modded`; terrain and datapack structures render
   - [ ] the villagers' skins show; dialogue buttons, shop GUI, `/friends`, recruiting a companion and its gear menu work
   - [ ] `/skills`, `/quests`, `/market`, backpack and waystone GUIs, an anvil rune, wand spells (action-bar mana)
   - [ ] `/realm tp <realm>` (admin) into each of the 7 realms: sky, terrain, return with the key
   - [ ] `/spboss grove_warden`: boss bar, rig animation, telegraphs, loot; then a raid with `war_horn`
   - [ ] switching `survival` ↔ `modded` keeps inventories separate and doesn't disconnect
2. [ ] **Fix what the browser test finds**, especially ViaRewind cross-world teleports and NPC skins for 1.8 clients
3. [ ] **Real-host benchmark** on Codespaces with players online (`/spark profiler`). Pre-generate the modded world (`/chunky radius 3000`) and set a world border
4. [ ] **26.2 client track:** if 26.2 clients connect, decide whether the modded server should target them first. That would unlock display-entity models (BetterModel) and custom items for those players
5. [ ] **Balance pass** on coin income, boss health and drop rates after real play

## Not planned

New blocks, items or entity models for 1.8 clients, GeckoLib, Create, and new sky or fog rendering. These need a client fork.
