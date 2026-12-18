# Minecraft Server Setup (v1.21.5)

This repository contains the configuration for a **Velocity-proxied Minecraft server** with multiple backend servers.

## PLEASE NOTE:

this repository is a 1.21.5 server, I am currently working to get it to 26.2!

---

# 🚀 Quick Start

## 1. **Start the Servers**
Make sure Java and Python 3 are installed, then run this from the repository folder:

```bash
python3 startup.py --background
```

This starts a detached supervisor, which restarts all three servers if a process
exits or the Paper backend stops accepting connections. It retries failed starts
with a delay and remains running after the terminal closes. To stop it
intentionally, run:

```bash
python3 startup.py --stop
```

On Windows, use `py startup.py --background` and `py startup.py --stop`. For
foreground operation, run `python3 startup.py`; press `Ctrl+C` to stop it.

## Modded Survival server (Paper 26.2)
A second backend in `modded/` runs **Paper 26.2** with new world generation
(Terralith, Terratonic, Incendium, Nullscape, Structory, Dungeons and Taverns,
Explorify, Towns and Towers) and the **SurvivalPlus** plugin from
`survival-plus/`. That plugin adds skills, magic, runes, legendaries,
backpacks, waystones, an economy, quests, pets, 7 realm worlds, bosses, and
Sakura Village with villagers and companions. The original survival world is
not touched. In game, type `/server modded` to go there and `/server survival`
to come back.

- `startup.py` downloads the server jar, plugins and datapacks on first start
  (`fetch_content.py`, pinned and hash-checked in `content.lock.json`). Some
  datapack licenses don't allow them to be committed.
- Each Paper server's heap is sized from the machine's RAM automatically. Set
  `PAPER_MEMORY=4G` (for example) to override it. GC pauses are logged to
  `<server>/logs/gc.log`.
- To rebuild the plugin: `cd survival-plus && gradle build` (Java 25), then copy
  `build/libs/SurvivalPlus.jar` into `modded/plugins/`.
- Player commands: `/skills /quests /achievements /bal /sell /market /realm
  /village /friends /factions /companion`. Sora offers directions through
  `/companion guide`. Admin: `/spboss <id>`, `/spevent <event>`,
  `/realm tp <realm>`, `/village rebuild`.
- Optional village scenes are stored in `plugins/SurvivalPlus/village-scenes.yml`.
  NPC skins use the signed-profile integration in `proxy-npc-skins/README.md`.
  Paper and Velocity need access to the shared NPC profile directory.
- See `MOD_COMPATIBILITY.md`, `DEVELOPMENT_ROADMAP.md` and
  `PERFORMANCE_BENCHMARKS.md` for what works on which client.

## Unsafe Enchantment Levels
The Paper server includes an operator-only `/unsafeenchant` command for levels
above Minecraft's normal limits. Hold the item in your main hand and run, for
example:

```mcfunction
/unsafeenchant knockback 32767
```

The command accepts levels up to `2147483647` (the maximum signed integer).
This changes the held item through the server plugin API; vanilla `/give`
commands still enforce their own level parsing limits. Very high enchantment
levels can cause extreme gameplay effects.

## Wandering NPCs
The Paper backend includes the premade **NpcPlugin** for Minecraft 1.21.5. It
supports player-like NPCs, custom skins, paths, and a built-in Wander AI goal.
This is a server plugin, not a Forge/Fabric or Eaglercraft client mod. Jenny
does not have a compatible Paper/Eaglercraft build for this server. The
operator-only `/anime100` and `/anime100 clear` commands are provided by
`server/plugins/AnimeSpawner.jar`, which uses NpcPlugin's API.

Operators can run `/anime100` in-game to create 100 NPCs around their current
location. The command gives them random anime-inspired names, randomly assigns
signed versions of the PNG textures in
`server/plugins/AnimeSpawner/skins/`, and saves them with a Wander goal. Skin
PNGs are read from disk and converted to signed Minecraft textures by
NpcPlugin's MineSkin integration when the batch starts. NPCs spawn one every
five ticks (about 25 seconds total), and no NPCs are created if no signed skin
can be loaded. The included textures were downloaded from public entries in
the [MineSkin gallery](https://mineskin.org/skins), tagged anime, girl, female,
or cute; the local filenames describe each selected entry. Add or remove PNG
files in that directory to change the random skin pool. Run `/anime100 clear`
to remove the batch, or `/anime tp <name>` in-game to teleport to one of its
NPCs (name matching ignores case). Use `/anime100` in an area with enough safe,
already-loaded terrain within 32 blocks. One hundred player-like NPCs can
increase server and client load; test in an area where that many NPCs are
acceptable.

NpcPlugin's editor can also set custom skins: install skin PNGs under
`server/plugins/NpcPlugin/skins/`, then select their server-relative paths in
the NPC editor.

NpcPlugin references:
[Modrinth project](https://modrinth.com/plugin/npc-plugin),
[commands](https://github.com/Eisi05/NpcApi-Spigot/wiki/PLUGIN-Commands),
[goals](https://github.com/Eisi05/NpcApi-Spigot/wiki/PLUGIN-Goals), and
[skins](https://github.com/Eisi05/NpcApi-Spigot/wiki/PLUGIN-Skins).

## Horror Ambience and Lucky Blocks
The Paper backend includes two server-side plugins for Minecraft 1.21.5:
[AmbientEvents](https://modrinth.com/plugin/ambientevents) adds randomized
horror ambience, and [LuckBlocksPlus](https://modrinth.com/plugin/luckblocksplus)
adds lucky blocks. No client modpack is installed.

LuckBlocksPlus is configured to give players in the `world` a 1% chance to
find a lucky block while mining stone, deepslate, and common stone variants.
Operators can use `/lb give <player> [amount]` to give lucky blocks or
`/lb editor` to adjust rewards and settings. The plugins load the next time
the Paper server starts; restart the server to activate them.

## Operator Command Feedback
The world datapack disables `sendCommandFeedback` in the Overworld, Nether, and
End. Successful command results such as `/summon` are still shown to the
operator who ran the command, but are no longer broadcast to other operators.
Run `/reload` or restart the Paper server to apply the setting. Server log
entries are unchanged.

## 3. **Joining the Server**
In the ports tab set port 25567 to public and copy its https address
Then change the https:// to wss:// and thats your ip!
