# How the bots changed

[Overview](../README.md) · [Measurements](BENCHMARKS.md) · [Original combat notes](COMBAT-AI.md)

## 1.0.7 · Waiting for a perfect hit

The boss used to wait for a full attack charge. On the axe kit it lost 17–23 to T3. With the target set to 97%, it won 33–7. The small damage trade bought it the first hit in a close exchange. Those are historical sets of 40 from the [tier tuning notes](../src/main/java/carpetf/bot/Tier.java). I’d rerun them before applying the same rule to a new kit.

## 1.1.0 · Moving the rules out of the bot

A lethal hit means different things in a duel and a match with several lives. The [Mode interface](../src/main/java/carpetf/bot/Mode.java) gives a match control over enemy selection, damage and knockouts. This let the queues and team modes move into Riftlands PvP while other modes kept using the same bots.

There was a cost. In a 150-bot free-for-all, repeated membership lookups showed up in 913 of 6,227 profiler samples. The same question came up during targeting, threat checks and focus fire. [Modes.of](../src/main/java/carpetf/bot/Modes.java) now caches both matches and misses by UUID. The cache expires each tick. Claiming or releasing a player clears it early so another lookup in the same tick sees the new membership.

## 1.1.3–1.1.6 · Finding the mistake behind a loss

The lower tiers made a useful debugging case. Worse aim barely changed the result of T3 fighting two T5s. Slower item use and later healing moved the solo bot from 6 wins in 24 to 14 in 24. That pointed to how long the pair could stay alive. The samples were small, so the next step was to look inside the exchanges.

[Exchange telemetry](COMBAT-AI.md) showed T5 taking three or more hits without replying in roughly 21–25% of exchanges. The other tiers did that in 1–3%. An experimental combo escape barely moved the result. The failed experiment is worth keeping in the notes because it rules out a straightforward explanation for that run.

The tactical layer added short commitments to make movement less erratic. It also introduced a bug. A bot that decided to back up would sometimes finish backing up while its opponent stood in reach. The [interrupt in TacticalLayer](../src/main/java/carpetf/bot/TacticalLayer.java) lets an almost charged swing break that commitment. The [decision tests](../src/main/java/carpetf/bot/SkillTests.java) use the same idea of isolating one choice, this time for healing.

## 1.1.8 · Building the centre while the lobby waits

![Four alternative arena palettes from the generator](media/peaks.png)

Earlier maps picked a centre by biome. The Colosseum became the default in 1.1.8. It contains 84,341 blocks. [Royale](../src/main/java/carpetf/bot/Royale.java) passes a deadline 20 ms ahead to [RoyaleArena](../src/main/java/carpetf/bot/RoyaleArena.java), which keeps its place between ticks. That deadline is a budget. A row of terrain work can run past it before the next check.

[Compare the earlier designs, the Colosseum and three smaller landmarks](ARENAS.md).

## 1.1.13 · Making an exception explicit

The [Champion](../src/main/java/carpetf/bot/Champion.java) is a raid encounter. It gets extra health, reach and regeneration to face a group. Keeping those modifiers in a separate form makes it clear which fights can be compared with the ordinary tiers.

## What the tests still miss

A tournament can tell me how two bots compare with the same equipment. It can’t tell me whether a human recognises the opponent as a player of their own rank. The [playtest protocol](PLAYTEST.md) describes how to check that separately. The [technical audit](TECHNIQUE-AUDIT.md) records the gaps that prompted earlier experiments.
