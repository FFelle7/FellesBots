# How much does the kit change a fight?

[Overview](../README.md) · [Fight data](data/fights.csv) · [Healing trials](data/skills.txt) · [Zone checks](data/zones.txt)

## F-Bots 1.1.14 · December 13, 2026

With swords, T1 beat T2 **33–7**. The average fight lasted 16 seconds. With `dia-v2`, the same pairing averaged 295 seconds and **31 of 40 fights ended in a draw**. T1 won the other nine. A five-minute cutoff tells us very little about who would win a longer fight. [Server summaries](data/results.txt)

![First tier wins, draws and second tier wins for each pairing](data/outcomes.svg)

The [sword kit](../src/main/resources/carpetf/kits.yml) gives each player a sword and four pieces of armour. The same file gives a `dia-v2` bot golden apples, healing, pearls, webs and a totem. The test changes the whole loadout together. It can’t attribute a difference to a single item.

### Reading the results

- The [harness](../src/main/java/carpetf/TestHarness.java) ran eight arenas at a time on a dedicated local Fabric server. Each pairing got 40 fights, with a 300-second game-time limit per fight. The server sprinted through ticks. The durations in the CSV are whole seconds of game time.
- The bots start eight blocks apart. Starting sides alternate. Each consecutive pair of fights swaps two seeded personalities. Hidden form variation is disabled. The seed fixes personality selection, but other game events can vary.
- The console scores a draw as half a win. For T1 against T2 on `dia-v2`, that gives (9 + 31 ÷ 2) ÷ 40 = 61.25%. Its outright win rate was 22.5%. The chart keeps those outcomes separate.
- The arenas share a world. When a fight ends, the harness clears non-player entities across the world, which can affect projectiles in another arena. For a closer comparison, rerun with `CARPETF_ARENAS=1`. Treat these as development measurements, especially with just 40 trials per pairing.
- The [player calibration plan](PLAYTEST.md) covers a separate question, how people rate the bots.

## When does a bot start eating?

[SkillTests](../src/main/java/carpetf/bot/SkillTests.java) checks the first 40 ticks of each scenario. It counts a trial once if a bot starts using a golden apple outside a protective web. It doesn’t require the bot to finish eating.

**Unsafe heal.** The bot starts low on health with a sword opponent 2.5 blocks away. Starting to eat in reach leaves it open to another hit.

**Opening.** The bot starts above its usual healing threshold. Its opponent stands 4.6 blocks away and swings at air every 12 ticks. An apple here can be a reasonable choice. Other actions can make sense too.

| Apple starts | T5 | T4 | T3 | T2 | T1 | Boss |
|---|---:|---:|---:|---:|---:|---:|
| Unsafe heal | 0 | 0 | 0 | 0 | 1 | 0 |
| Opening | 0 | 0 | 0 | 12 | 12 | 12 |

The jump from T3 to T2 lines up with the `HEAL_TIMING` threshold in [Technique.java](../src/main/java/carpetf/bot/Technique.java). [Survival.java](../src/main/java/carpetf/bot/Survival.java) uses that check to consider healing up to four health points above the normal threshold. T1 also took one unsafe heal. With [12 attempts per cell](data/skills.txt), that’s a case to replay before changing its settings.

## Can players escape a zone?

[ZoneTests](../src/main/java/carpetf/ZoneTests.java) passed 11 of 11 checks. The [server output](data/zones.txt) includes both directions of the block checks. An outside block stayed intact while an inside block broke. A blast from outside the zone can’t break the base either. The release test then moved the player beyond the former boundary.

## Historical server performance · 1.1.6

![Historical tick times in milliseconds for the cache-only change and the complete 1.1.6 release candidate](media/tick-time.svg)

The [profiling notes](COMBAT-AI.md) record two 150-bot runs at a target of 20 ticks per second. With just the membership cache change, the average was **14.3 ms**. With the other changes in the release candidate, it was **18.0 ms**. The latter run recorded 1,225 ticks. Its p99 was 42.3 ms and its worst tick took 71.8 ms, above the 50 ms budget.

The configurations differ in several ways. These older notes don’t include a hardware profile or a complete time series. They’re useful for understanding [why the cache exists](DEVELOPMENT.md). The next section has current numbers.

## How many bots a server can hold

Measured on December 22, 2026 with [LoadTests](../src/main/java/carpetf/bot/LoadTests.java) on a Ryzen 5 5600X: a flat world, 4 GB of memory for the server, nobody connected. Every bot fights. A tick may take 50 ms. Old is version 1.1.14 before the faster search for nearby players. Each run lasted 20 seconds, old and new in turn.

| Bots | Where | Average tick, old → new | Ticks per second, old → new | New: half under | 95% under | 99% under |
|---|---|---|---|---:|---:|---:|
| 100 | Arena | 9.2 → 9.0 ms | 20 → 20 | 8.8 ms | 11.7 ms | 13.2 ms |
| 100 | Arena, again | 9.7 → 9.0 ms | 20 → 20 | 8.4 ms | 13.4 ms | 15.8 ms |
| 200 | Arena | 16.9 → 15.5 ms | 20 → 20 | 15.3 ms | 19.4 ms | 21.4 ms |
| 200 | Arena, again | 15.5 → 15.7 ms | 20 → 20 | 14.7 ms | 22.1 ms | 27.4 ms |
| 500 | Arena | 45.3 → 43.8 ms | 20.0 → 19.8 | 42.1 ms | 60.9 ms | 68.0 ms |
| 500 | Arena, again | 36.2 → 33.0 ms | 20 → 20 | 32.4 ms | 40.0 ms | 49.0 ms |
| 100 | Loose in the world | 26.4 → 21.5 ms | 20 → 20 | 19.9 ms | 30.4 ms | 40.5 ms |
| 200 | Loose in the world | 51.5 → 32.6 ms | 19.1 → 20.0 | | | |
| 500 | Loose in the world | 86.2 → 46.0 ms | 11.5 → 20.1 | 44.2 ms | 58.2 ms | 66.3 ms |
| 500 | Loose in the world, again | 92.5 → 51.0 ms | 10.7 → 19.2 | 50.4 ms | 62.2 ms | 68.6 ms |

- **Loose bots:** about 1.8 times as fast with 500. Every mob used to ask every bot how far away it was; now it asks only the ones nearby and finds the same bot.
- **Arena:** the difference is within what two runs differ by anyway. Mobs don't take part there.
- **Memory:** the server creates 26 to 40% less garbage per tick at 100 and 500 bots, in both cases.
- **500 loose bots are at the edge.** Two earlier pairs also gave 46 ms and 20 ticks, but in a slower one the new code took 67.9 ms and held 14.4 ticks (old: 126.4 ms and 7.8). Give 500 bots an arena, and see below for what players add.

Some runs overlapped with light work on the same computer.

### With players connected

Ten players join over the network, read everything the server sends and walk around ([RealPlayer](../src/test/java/carpetf/vanilla/RealPlayer.java)). One run of 20 seconds each.

| Bots, with 10 players connected | Average tick, old → new | 95% under | 99% under | Ticks a second |
|---|---|---|---|---|
| 100 in an arena | 28.4 → 28.6 ms | 38.6 → 40.9 | 44.4 → 46.0 | 20 → 20 |
| 100 loose in the world | 51.3 → **40.7 ms** | 63.9 → 50.8 | 80.5 → 56.4 | 18.2 → **20.1** |
| 500 in an arena | 91.0 → 77.4 ms | 120.0 → 106.0 | 143.5 → 121.7 | 10.2 → 11.9 |
| 500 loose in the world | 171.9 → **106.7 ms** | 223.9 → 132.4 | 255.6 → 147.1 | 5.5 → **8.7** |

**Plan for about 100 bots with players online.** 500 are too many, even in an arena. The ten players ran on the same computer and took part of its time, so a server with players elsewhere should do better.

## Reproduce the runs

Use a fresh checkout for testing. The harness changes terrain, removes entities and stops the server. Keep it away from a world you play in.

1. With JDK 25, run `./gradlew build` then `./gradlew runServer`. Review the Minecraft EULA in the generated `run/` directory and follow its instructions if you agree. Stop the server before configuring the test world.
2. In `run/server.properties`, use a fresh world name, `level-type=minecraft:flat`, `level-seed=20261204`, `server-ip=127.0.0.1`, `server-port=25679`, `view-distance=4` and `simulation-distance=4`. The logged tournament left `generator-settings={}`. Minecraft logged `No key layers in MapLike[{}]` at world creation and continued. The arena floor is at Y = −61.
3. Run each command separately from the repository root in a POSIX shell. The zone and skill checks used a second flat world with the same seed, port 25680 and view and simulation distances of 10. Save each run’s log before starting another.

```sh
CARPETF_ZONES=1 ./gradlew runServer
CARPETF_SKILLS=1 ./gradlew runServer
CARPETF_SAFETY=1 ./gradlew runServer
CARPETF_LOAD=500,40,120,arena ./gradlew runServer
CARPETF_TEST='dia-v2:t1-t2,t3-t4,t4-t5|sword:t1-t2,t3-t4,t4-t5' \
CARPETF_ROUNDS=40 CARPETF_ARENAS=8 CARPETF_SEED=20261204 CARPETF_TIMEOUT=300 \
./gradlew runServer
python tools/benchmark.py run/logs/latest.log build/results
```

On Windows, run the tournament in a new PowerShell session with the same world settings.

```powershell
$env:CARPETF_TEST = 'dia-v2:t1-t2,t3-t4,t4-t5|sword:t1-t2,t3-t4,t4-t5'
$env:CARPETF_ROUNDS = '40'
$env:CARPETF_ARENAS = '8'
$env:CARPETF_SEED = '20261204'
$env:CARPETF_TIMEOUT = '300'
.\gradlew.bat runServer
python tools/benchmark.py run/logs/latest.log build/results
```

[benchmark.py](../tools/benchmark.py) uses the Python 3.12 standard library. It extracts the fight records and writes a CSV and SVG in the output directory. [telemetry.py](../tools/telemetry.py) can also summarise exchange counters from the full server log.
