# F-Bots

Server-side PvP bots for **Minecraft 26.3** · Fabric · Java 25 · v1.1.14

I built F-Bots with AI assistance to give players a practice opponent they can fight on a vanilla client. One tricky part was deciding when a bot should *stop* doing something. A bot can pick the right distance, start backing up, then miss a free hit because it keeps backing up for one tick too long.

[Inside the bot](docs/DEVELOPMENT.md) · [Benchmarks](docs/BENCHMARKS.md) · [Arena gallery](docs/ARENAS.md) · [Commands and release notes](docs/GUIDE.md)

![The copper dome and arena floor of the Rift Colosseum](docs/media/overview.png)

*The Rift Colosseum, the default centre of a Royale match. This [offline render](tools/cornucopia/overview.py) uses the same generator as the game structure.*

## Follow one decision

1. [FakePlayer](src/main/java/carpetf/bot/FakePlayer.java) joins the server as a `ServerPlayer` with a local connection. Other players see a normal player entity.
2. [BotBrain](src/main/java/carpetf/bot/BotBrain.java) has a target. Its attack is still charging, so [TacticalLayer](src/main/java/carpetf/bot/TacticalLayer.java) can choose `SPACE` to stay outside the opponent’s reach.
3. The opponent steps closer. With at most one tick left to charge and a target within 3.3 blocks, `readyInReach` interrupts the movement plan. The bot gets another chance to choose what to do. It still has to aim and land the hit.

The [technique matrix](docs/technique-matrix.md) shows what each tier knows. [Tier](src/main/java/carpetf/bot/Tier.java) sets the timing and accuracy. Splitting those two lets a beginner try the same trick as an experienced bot and get the timing wrong.

## What I tested

- **Combat** · The [headless tournament](src/main/java/carpetf/TestHarness.java) ran 240 duels. With the `dia-v2` kit, 31 of 40 T1 vs T2 fights hit the five-minute limit. [See how the sword kit compares](docs/BENCHMARKS.md).
- **Healing** · In [144 scripted trials](docs/BENCHMARKS.md#when-does-a-bot-start-eating), T3 ignored all 12 chances to eat after an opponent swung at air. T2 took all 12. That’s the tier where `HEAL_TIMING` unlocks.
- **Arena boundaries** · All [10 server checks](docs/data/zones.txt) passed. One test tries 200 chorus fruit teleports inside a 16-block zone. Another checks that a player can leave after the zone releases them.
- **World generation** · The [offline verifier](tools/cornucopia/verify.py) rebuilt all nine shipped structures, checked chest access and compared their decompressed contents with the game files.

![Watchtower, shrine and camp rendered by the arena tools](docs/media/poi_contact.png)

![Tournament results split by kit and tier](docs/data/outcomes.svg)

## Run it

Use JDK 25. Build with `./gradlew build` on macOS or Linux, or `.\gradlew.bat build` in PowerShell. Install `build/libs/F-Bots-1.1.14.jar` and the matching Fabric API on a Fabric 26.3 server. The [version catalogue](gradle/libs.versions.toml) pins the development dependencies.

Join as an operator and open `/bot`. For a quick test in an empty practice world, run these commands one at a time.

```text
/bot spawn t3 sword Spar
/bot Spar
/bot remove Spar
```

The middle command opens the bot’s live inventory. For a test with no client, see [running the server checks](docs/BENCHMARKS.md#reproduce-the-runs).

F-Bots includes the bot library and Rift Royale. The separate Riftlands PvP mod supplies the duel queues, parties and fresh Royale maps. This repository contains the server mod, development tools and test data. The Git history starts with the 1.1.14 import. [Earlier changes](docs/DEVELOPMENT.md) come from the project notes.
