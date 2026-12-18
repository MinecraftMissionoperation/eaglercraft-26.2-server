# Eaglercraft Unified Survival 26.2

Velocity and NanoLimbo handle authentication. One Paper backend hosts survival,
SurvivalPlus, enhanced world generation and the additional realms.

## Start

Install Python 3 and Java 25, or use Docker Compose. From the repository folder
run the following in Codespaces or Linux.

```bash
PAPER_MEMORY=2G python3 startup.py
```

Use `Ctrl+C` to stop. For a detached supervisor use `python3 startup.py --background`
and `python3 startup.py --stop`. On Windows use `py` in place of `python3`.
In the foreground, enter Paper console commands directly. Prefix a command with
`@velocity` or `@limbo` to send it to that service instead. Each service has its
own input stream and process group.
Without Java on the PATH, startup uses Docker Compose. Use `--docker` to select it
explicitly, including when stopping a Docker deployment.

The first launch downloads hash-verified files from `content.lock.json` and copies
the source worlds and configuration into `.production/`. Paper may pause for
30 seconds before upgrading that copy. Back up `.production/` regularly because
it contains the live world and account data. The source worlds remain in place.
Connect through Velocity on port `25567`.

### Recover terrain after an accidental block placement

Stop the entire server first. Press `Ctrl+C` and wait for shutdown, or use
`python3 startup.py --stop` for a background supervisor and wait for it to exit.
For Docker, run `docker compose stop`. Do not start it during recovery.

Preview a known **pre-incident** backup, then repeat the command with `--apply`.
Replace the path below with your actual backup archive. A repository checkout
can also be used as the source with `--source .` if the original `server/world`
has not been changed. That older snapshot will discard subsequent terrain and
entity changes in the selected dimension.

```bash
python3 tools/restore_terrain.py --source /path/to/pre-tnt-backup.tar.gz
python3 tools/restore_terrain.py --source /path/to/pre-tnt-backup.tar.gz --apply
```

The default is the Overworld. Add `--dimension nether` or `--dimension end` to
include those dimensions, or specify any dimension repeatedly. The tool saves a
full runtime backup in `recovery-backups/` before changing terrain and retains
the displaced terrain under `.production/.terrain-restore-*/previous/`. Allow
enough disk space and time for the backup. Keep these files private because the
runtime contains account data. Plugins, datapacks, custom realms, player records
and balances remain in the live runtime. Player positions are retained, so check
that players have safe footing after the rollback. Restart with the usual
startup command once the restore succeeds.

### Startup troubleshooting

Paper can open its port while it is still loading the world. The supervisor waits
for Paper's `Done (...)! For help` message and the listener before starting
Velocity. World loading may take several minutes on a Codespace. Java native
access and `Unsafe` warnings can appear during normal startup.

The default Paper heap is capped at 4G and starts at up to 512M. On a small
Codespace, set `PAPER_MEMORY=2G` as shown above. Exit code 143 indicates termination
by SIGTERM or an equivalent exit. It does not identify the sender. The supervisor
prints available cgroup memory counters after a termination. Check Codespaces
resource usage and those counters if the process keeps restarting. The Java
services run in separate process groups so terminal signals are managed by the
supervisor. A signal sent directly to a Java process can still stop it.

After an early Paper termination, startup retries once with Velocity initialized
first. Three consecutive failures before 60 seconds of stable operation stop
automatic retries. If this happens, inspect the reported error and Codespaces
system logs before starting again. During the alternate startup, wait for
`Paper is ready and accepting connections` before joining.

Avoid `git add .` while the server is running. The runtime and source folders can
contain player data, authentication databases and logs. Review `git status` and
stage only the code or configuration files you intend to publish.

## SurvivalPlus

SurvivalPlus from `survival-plus/` adds skills, magic, runes, legendaries,
backpacks, waystones, an economy, quests, pets, seven realms, bosses and Sakura
Village with villagers and companions.

- To rebuild the plugin: `cd survival-plus && gradle build` (Java 25), then copy
  `build/libs/SurvivalPlus.jar` into `modded/plugins/`.
- Player commands: `/skills /quests /achievements /bal /sell /market /realm
  /village /friends /factions /companion`. Sora offers directions through
  `/companion guide`. Admin: `/spboss <id>`, `/spevent <event>`,
  `/realm tp <realm>`, `/village rebuild`.
- Optional village scenes are stored in `plugins/SurvivalPlus/village-scenes.yml`.
  NPC skins use the signed-profile integration in `proxy-npc-skins/README.md`.
  Paper and Velocity need access to the shared NPC profile directory.
- Sakura Village now checks the full building area for dry, level ground and
  grades the surface before placing cottages. An operator can run
  `/village rebuild` to create a new surface village and move its NPCs there.
  The old buildings and any player changes remain in place. Existing villages
  are left untouched until an operator requests a rebuild.
- Startup installs updates to the bundled `SurvivalPlus.jar` and keeps the
  previous version in `.production/migrations/plugin-backups/`.
- A locally generated datapack aligns new Dungeons and Taverns witch villas
  to the surface. Other structures retain their original placement rules.
  Existing chunks remain unchanged. Before enabling the pack, startup saves a
  verified full runtime backup in `recovery-backups/` and the previous
  `level.dat` in `.production/migrations/surface-alignment/`. Allow enough
  disk space and time for this one-time backup.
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
