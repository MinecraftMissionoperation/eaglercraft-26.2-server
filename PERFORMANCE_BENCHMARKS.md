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
| `-Xms4G -Xmx4G` + G1 flags (Aikar subset). Override with the `PAPER_MEMORY` env var | `startup.py` | A fixed, large-enough heap means fewer and shorter GC pauses |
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

## After

_Not measured yet: Java isn't installed on the dev machine where these changes were made, and the server runs on Codespaces._
