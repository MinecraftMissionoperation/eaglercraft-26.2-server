# Development Roadmap

The ground rule: browser players run EaglercraftX 1.8.8. A feature only counts as done once someone has used it from that browser client. A Paper server that starts isn't proof. See `MOD_COMPATIBILITY.md` for why each item lives here and not in a mod.

## Done
- [x] Phase 1 – repository audit and compatibility matrix
- [x] Phase 2a – config and JVM performance pass (`PERFORMANCE_BENCHMARKS.md`). **The "after" numbers are still needed from the real host.**

## Next, in order (one Git checkpoint each, tested in the browser)

### Phase 2b – Performance
- [ ] Measure "after" with spark on Codespaces
- [ ] Install Chunky (Paper build), pre-generate a radius of 3,000 blocks around spawn, and add a world border
- [ ] Cap `/anime100` (or make it load-aware) if spark shows NPC pathfinding as a hotspot

### Phase 3 – Expanded survival (new world, or new chunks only)
- [ ] Worldgen: Terralith + Tectonic datapacks matching 1.21.5. Test which blocks get downgraded in the 1.8 client
- [ ] Original plugin `survival-plus` (one Gradle project, same layout as `anime-spawner/`), built feature by feature:
  - waystones (lodestone + GUI), backpacks (chest GUI), per-player loot chests
  - affixed gear rarities (lore + attributes), cooking recipes, combat weapon classes
  - mob variants (renamed vanilla mobs with gear and abilities)

### Phase 4 – Dimensions
- [ ] One datapack dimension first (e.g. a floating sky-islands realm on the "end" effects) with a portal, structures, a boss and a reward
- [ ] Then add more, one at a time

### Phase 5 – Animation
- [ ] Prototype an armor-stand rig: bones, keyframe interpolation, server-side blending. Measure the packet cost per rig before using it for bosses

### Phase 6 – Anime NPCs and companions
- [ ] Build on NpcPlugin + AnimeSpawner: dialogue trees in chest GUIs and chat, friendship points stored per player, recruiting a companion (follows the player, fights alongside), outfits (skin swaps), quest chains, NPC villages

## Not planned (needs a client fork, see the compatibility doc)
New blocks, items, entity models, GeckoLib, Create, new sky and fog rendering.
