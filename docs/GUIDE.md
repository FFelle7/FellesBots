# F-Bots operator guide and release notes

[Project overview](../README.md) · [Benchmark runs](BENCHMARKS.md)

These notes follow the releases that introduced each feature. Some sections describe older server setups.

Bots that PvP like real players, for Fabric 26.3. Server-side only: players join with vanilla, Lunar Client, or
anything else, and no client mod is needed. Everything is in a chest menu.

## Install
Put `build/libs/F-Bots-<version>.jar` in the server's `mods/` folder. The build bundles selected Fabric API modules. Use the matching full Fabric API for registry sync.

## Using it (1.1.0: bots only)
Since 1.1.0 F-Bots is the bot library of the PvP server. Duels, FFAs, team fights, the Gauntlet, the Trainer, the
spawn, kits for players, queues and parties all live in **Riftlands PvP** (command `/pvp`), which needs this mod. What stays here:

- the bots and all their AI, the kits (bots fight with the same ones), leaderboards and legends, Rift Royale;
- the game-mode API other mods build on: `Mode`/`Modes` (who may hurt whom, what a lethal hit means, who a bot
  fights), `BotArena` (FFA-style arenas), `BlockJournal` (undo every block a match changed, per round, gradually
  or rolling), `Alliances` (FFA coalitions);
- zones (`carpetf.zone`): square areas nobody can leave, each with its own world border sent only to its members.
  The server collides players and bots with that border too, and pearls, chorus fruit, portals, spectator teleports,
  building or blowing up blocks outside a zone are all stopped. Rift Royale's shrinking border is a zone now, so it no
  longer takes over the world border.

| Command | What it does |
|---|---|
| `/bot` | Operators: the bot list (tier, kit, mode, respawn, invincible, teleport, remove), settings and Rift Royale |
| `/bot <name>` | Operators (1.1.3): the bot's whole inventory (armor, offhand, inventory, hotbar with the held slot marked), read only, its tier and kit in the title, health, effects and target on the info item; kept up to date while open |
| `/bot spawn <tier> [kit] [name]` | Operators: a bot where the command runs (for command blocks and the console) |
| `/bot remove <name\|all>` | Operators |
| `/bot debug <name>` | Operators: what a bot is doing and why, once a second (repeat to stop) |
| `/bot leave` | Everyone: leave the match you're in (any mode) |
| `/royale leave`, `/royale stop` | Rift Royale |
| `/kill players`, `/kill items`, `/tpalll [player]` | Operators |

Kits (`carpetf/kits.yml`): beast, dia-smp, dia-v2, axe, smp, vanilla (crystal), and since 1.1.0 sword, uhc, pot,
nethop and mace.

`CARPETF_ZONES=1 .\gradlew.bat runServer --offline` runs the zone containment tests (`ZONETEST` lines).

## Unreleased: nothing of yours gets lost

- **Your inventory survives a crash.** While a Royale has your things, a copy (inventory, selected slot, game mode and
  place) waits in `<world>/carpetf_recovery/<uuid>.json`. If the server dies in the middle of a match, or you are dead
  when it ends, you get everything back when you next join or respawn. Without a saved copy you don't go in. A copy that
  can't be read is renamed to `….damaged-<time>` and never applied halfway, so an operator can still look at it.
- **Bots leave player files alone.** A bot no longer writes player data, statistics or advancements, so one that shares a
  name with a player can't overwrite theirs. It also stays out of the name cache.
- **Damaged files are kept.** An unreadable `leaderboards.json` or `carpetf_normal.json` is renamed instead of being
  overwritten with an empty one. Files are written to a temporary file first and then swapped in.
- `/bot leave` works for everyone and `/bot debug <name>` is a command of its own. Every admin menu checks for operator on
  each click, not only when it opens.
- An error in one match ends that match. The server and the other matches carry on.
- Explosions outside an arena can't break the floor and walls inside it.
- Experience orbs last their usual five minutes again while there are no bots (15 seconds with bots).
- After a respawn or a dimension change you hear and see nearby effects again with 16 or more in the player list.
- The second overworld (`carpetf:normal`) is only created with a mod that uses it (one that depends on `carpetf`, or
  Riftlands), or where someone has already been in it. `-Dcarpetf.normalWorld=true` forces it on.
- Leaderboards keep every player, but at most 1,000 bots per kit: the best 100 and the most recent.
- Spawning a bot is cheaper: bots no longer count towards advancements.

## 1.1.13: the champion form

`carpetf.bot.Champion` gives one bot far more than a player has, for Riftlands PvP's "Fight the Final Boss"
(numbers and measurements in its javadoc). Tournaments: `boss+champion-2boss`, or
`+champion_health_reach_knockback_speed_damage_regen_resist` to try other numbers. The dev server now loads Fabric's
registry sync (dev only), without which the Royale ticket type cannot register and the server does not start.

## 1.1.8: Rift Royale overhaul, ghost spectators, quiet chat

- **Rift Royale map mode** (with Riftlands PvP 1.0.7, which provides the worlds): every match is a fresh 2.5k or 5k map
  (the old 5k / 10k spreads), ringed by a massive mountain at the border. Centrepiece: **the Rift Colosseum** (replaces
  the per-biome cornucopias; a colosseum with a domed temple and a beacon whose beam shows the middle). Chests are
  scattered over the whole map (about one per 64x64; tier 0 on the outskirts, 1 further in, 2 near the middle, placed
  when their chunk loads), points of interest (watchtower, rift shrine, raider camp) carry tier-2 loot, and half of
  them are kept by an **unkillable guardian** (Tier 0, the mace kit with elytra, rockets and pearls, topped up, leashed
  to its spot, only fights within 26 blocks). **Lives** (default 3): a death with lives left drops the looted items,
  and the fighter falls back in from the sky at a random spot inside the border with slow falling and the starting kit.
  **Start kit**: full or weaker (one material down, no totems, half the extras). In solos, bots that meet while calm may
  **team up** (personality "chill"; up to 3, not once only 4 teams are left). A rare **Revive Beacon** in a temple chest
  brings every teammate who is out back (alone: one more life); bots use it too.
- Loot (`RoyaleLoot`): four tiers, Breach maces, Lunge II/III spears, more of everything.
- **Ghost spectators** (`carpetf.spectate.Ghosts`): Adventure, invisible, invulnerable, flying, never sent to fighters'
  clients, can't touch blocks, items or fighters; hotbar: watch the best fight, an underdog (outnumbered or climbing
  with fresh kills), pick a fighter, next fighter, leave. Royale eliminations and the PvP mod's spectators use it.
- Chat: no "bot joined/left the game" by default (`BotNotices`; the PvP mod has a per-player toggle), no alliance or
  betrayal lines.
- Structures: `tools/cornucopia/designs/colosseum.py` and `designs/poi.py` (`python tools/cornucopia/poi_preview.py
  --export`), checked for walkability and rendered like the cornucopias.

## 1.1.7: pressure-plate webs
- **PLATE_WEB** (T4 and up): a target standing in water can't be webbed normally (vanilla 26.3 washes the web away
  within a second or two). The bot puts a pressure plate on the target's feet (clicking the ground through the
  water; the plate pushes the water out and water can't wash it), then a cobweb on top of the plate, which lands at
  head height and stays. Same gates as other offensive webs (T4/T5 any time, T3+ only to heal or trap a fleeing low
  target). Test flag `noplateweb` turns it off.
- **Crafting plates**: at an inventory refill, a bot with cobwebs and logs or planks but no plate crafts 4 plates (2 logs
  or 8 planks) through the real recipe book, so any wood type works. It needs one free inventory slot: a full kit
  (dia-v2, dia-smp) crafts once a potion has been thrown or a bucket used.
- Measured (dia-v2, 40 fights, `CARPETF_TIMEOUT=1200`): T4 with vs without 19-21, T2 with vs without 20-19: neutral on
  flat arenas. T4 completed 94 plate webs in those fights, T2 13; about half the attempts end after the plate because
  the target stepped off. Untested against humans and in tunnels or water-heavy terrain.

## 1.1.6: stabilization
Details: `docs/COMBAT-AI.md` (1.1.6 section).
- **Performance**: `Modes.of` (which mode a player is in) is answered once per player per tick. Profiled with JFR it was
  15% of all server time with 150 bots. 150-bot FFA at 20 TPS: avg 22.7 → 18.0 ms, p99 53 → 42 ms on the release candidate (cache alone: 14.3 / 34; 1.1.4: 20.3 / 46).
- **Classic engine**: `/bot` → Settings → "Classic combat engine" switches every bot to the 1.1.4 combat behaviour
  (saved in `options.properties` as `classic-engine`); off = the tactical engine.
- **Boss**: outcome evaluation: each objective is scored by what it achieved against this opponent and later choices
  shift toward what works (strength mastery⁴: boss full, T1 ~2/3, T2 ~1/3). Boss vs T1 (sword, 48 fights) 77%, 67% without.
- Fixes: a charged swing in reach interrupts the spacing objective (it used to veto the attack); jump resets are armed
  at the hit event and executed every tick (move() doesn't run on every tick); routine webbing is a T4/T5 habit, T3+ web
  only to make room to heal or to trap a fleeing low opponent; patience against opponents seen backing off after trades;
  combo escape (noticing scales with mastery).
- Tests: per-system switches (`noperception`, `notacticmove`, `notacticheal`, `nospacing`, `nocommit`, `oldfirst`, `oldjr`,
  `nooutcome`, `nocontextweb`, `nopatience`, `nocomboescape`, `appleonly`, `engine114`), exchange telemetry (initiated,
  first hit, won/lost, disengaged, combos), movement arbitration log ("t arb A->B"), kiting variants `kite2`,
  `kitestrafe`, `fakekite`.

## 1.1.5: tactical layer
Details and measurements: `docs/COMBAT-AI.md` (1.1.5 section), `docs/TECHNIQUE-AUDIT.md` (every technique, evidence level).
- **TacticalLayer**: instead of a fixed priority order, bots score objectives (attack, keep spacing, punish, bait,
  disengage, heal, re-engage, defend, reposition) against what they perceive, what they remember of the opponent and what
  their kit allows, with commitment, hysteresis and interruptions. Multi-step: bait then punish, disengage then heal then
  re-engage. Movement only; aiming and clicking stay where they were.
- **Perception**: decisions read the opponent a reaction time late, and predict its movement only as well as the tier can.
- **Progressive mastery** (`Skill.mastery`, T5 0 … boss 1) instead of on/off unlocks: cooldown spacing from T4, first hit
  from T5 (beginners anticipate less), decision cadence, read accuracy and choice noise all scale with it.
- **Lapses**: moments of sloppy play at the research notes' rate (T5 8 per 30 s … T1 0.8, boss none).
- Fixed: S-taps fought the new spacing; routine cobwebs cost more than they gained (bots with the layer place no
  offensive webs; getting out of webs is unchanged); jump read made bots worse (experimental again).
- New reads: overextension punish (T2+), bait (T2+).
- Tests: scripted styles `rusher`, `jitter`, `turtle` (plus `spam`, `kite`, `critall`), per-tick fight traces
  (`CARPETF_TRACE_FIGHTS=n`), exchange and jump-reset telemetry, `tactics`/`notactics` flags.

## 1.1.4: combat intelligence
Full write-up: `docs/COMBAT-AI.md` (audit, architecture, failed experiments, what's left), `docs/technique-matrix.md`
(all 78 techniques by tier, regenerate with `python tools/technique_matrix.py`), `docs/PLAYTEST.md` (calibrating
against real players).
- Bots remember what they've seen of their opponent (`OpponentModel`): estimated health (never the real number),
  whiffs, what they do after being hit, when they heal. Memory grows with tier.
- New: cooldown spacing (boss), whiff punish (T3+), shield read, jump read and heal timing (T2+); lower tiers misjudge
  reach and whiff (T5 hits 84-87% of swings, T4 94%, T3+ ~100%); T5 spam-clicks like a beginner.
- `/bot debug <name>`: what a bot is doing and why, once a second, plus what it believes about its opponent.
- Tests: `CARPETF_SKILLS=1` (single decisions per tier), uneven sides, seeded mirrored personalities (`CARPETF_SEED`),
  95% intervals on every result, `nums_tX`/`tech_tX`, scripted styles `spam`/`kite`/`critall`, telemetry
  (`python tools/telemetry.py run/logs/latest.log`).

## 1.1.3: tiers you can trust
- Hidden form stays inside the tier (a low or high version of it, at most 0.45 tiers off). Before, 20% of bots were
  "washed" (a tier or two worse), "boosted" or "cracked", so a T3 could play like a T5 and a T5 like a T4.
- Outnumbered fights: FOCUS_FIRE and LINE_UP (T4 and up), see Technique; heals and refills count every enemy close
  by, not just the target.
- Tiers spread out (measured on dia-v2, the default kit, 20-minute fights, random personalities): swing consistency
  (Skill.LATE) T5 0.95, T4 0.85, T3 0.65, T2 0.33, T1 0.1; T5 heals late and is slow with items, T4 a bit.
  dia-v2: T1-T2 32-16, T2-T3 59-34, T3-T4 22-2, T4-T5 24-0; T1/T2/T3 vs two T5s 23-1 / 19-5 / 18-6 (were 8-12).
  Sword: T1-T2 20-4, T2-T3 18-6, T3-T4 18-6, T4-T5 24-0, boss-T1 15-9. Still no tier beats two of the tier right
  below it (T2 vs 2x T4 0-23): that needs about two tiers of skill difference.

## 1.1.2: borders, and the modes all in /pvp
- Rift Royale is set up from Riftlands PvP's `/pvp` menu now; `/bot` is only the bot tools. `/royale join|leave|stop`
  still work.
- Bots next to a zone border (the spawn's edge, an arena's) no longer break. Before, a bot whose target stood past the
  border walked into it and stood there (`CARPETF_BORDER=1`: stuck 23 of 25 s, put back inside 449 times); now someone
  past the border is not a target unless in reach across it, routes and pearl landings use the zone's border instead of
  the world's, and bots ease away from a zone's edge like they do in FFA arenas. Vanilla rounds a border's collision
  out to whole blocks, so the escape check uses that wall: players pressed against a border that isn't on the block
  grid were teleported back every tick.
- `CARPETF_BORDER=1 .\gradlew.bat runServer --offline`: bots fighting along a border, into a corner, with a target just
  outside, mace and SMP kits (`BORDERTEST` lines).
- Tournaments take uneven sides: `t4-2t5` is one Tier 4 against two Tier 5s (the lone bot fights whoever is near).

## With nobody to fight (1.1.1)
- Bots notice other bots from 48 blocks (in sight) or 12 (heard); in Rift Royale 128. People as before: 32 and 8, in Royale 96.
  Someone a bot gave up on has to be seen again, hearing them behind a wall is not enough for 15 seconds.
- FFA bots, and bots placed by hand that fight, wander (`Roam.java`): within 40 blocks of where they ran out of things to do, inside
  their zone or arena, without digging. Punching bags, duel bots and bots with a named target stay put.
- In Rift Royale they go for chests that still hold something, then for opponents within 128 blocks, then wander the safe area,
  drifting inward. Bots only open Royale chests, never a player's.
- `Roam.travel` is how they cover long distances: round an obstacle first, then a longer drop (up to 11 blocks, only when healthy), a
  shore level with the water, and digging last. Going after someone more than 20 blocks off uses it too, except in modes with sides.

Bots-only Rift Royale, 30 solos, 5000-block spread, time spent standing around (no target, under 3 blocks in 5 s): 1.1.0 5.0 %,
23.5 %, 20.8 %; 1.1.1 1.4 %, 1.2 %. In glass boxes 0.1 % and 0.0 %. Drop points are random, so compare several matches.

## Tiers
T4 plays like an average player and T5 worse; T1 like the best players in the world, T0 better than anyone alive, and
the **Final Boss** perfectly. Bots never get more reach, damage or information than a player would: a tier changes how
well they play and which techniques they know at all.

What keeps them from feeling like hacks:
- **A mouse, not a snap.** Every head movement turns at the tier's mouse speed: looking down to pot, flicking to place a
  web, turning back to you. They aim where you were a moment ago (good tiers lead you), and a swing only lands if the
  crosshair is really on you. Like a real crosshair, it can't hit through a cobweb.
- **A hotbar and an inventory.** Switching items takes a moment. Anything not on the hotbar has to be dragged there with
  the inventory open: standing still, not hitting. Worse tiers are slower at it and do it at worse moments.
- **Only what a player can see.** They need to see you to go after you, and they time shield blocks from your visible
  swing rhythm, not your hidden attack cooldown.

How they fight (T4 and up unless noted), from how strong players actually play 1.9+ combat:
- **First hit.** Reaction time is for surprises. An approach they watched coming, they click on as you enter reach,
  not a reaction time later (T4 is still a couple of ticks slow).
- **Sprint hits and W-taps** (T3+). They step into each swing so it lands with full sprint knockback, then S-tap to keep
  combo spacing.
- **Smart crits** (T2+). A jump crit only when you can't punish the jump: you're webbed, eating, just lost your shield,
  in the air, looking away, your sword isn't charged, or you're point blank. Otherwise a sprint hit from the edge of
  reach. Crit spam is easy to read; a sprint hit knocks a jumping player away.
- **Trading** (T3+). They never hang in the air waiting for a crit while drifting out of reach. T3 hits straight back
  when hit; T2 and up take the free crit on the way down instead.
- **Strafing off your aim** (T3+), and changing direction when hit.

| | T5 | T4 | T3 | T2 | T1 | T0 | Boss |
|---|---|---|---|---|---|---|---|
| Reaction | 450 ms | 250 ms | 200 ms | 150 ms | 150 ms | 100 ms | 1 tick |
| Clicks | Spam | Mostly charged | Charged | Charged | Full | Full | Full, every time |
| Crits | Never | Rarely | Often | Pre-jumped | Pre-jumped | Almost all | All |
| W-tap / S-tap / jump reset | Rarely / - / - | 60% / - / 15% | Most / 20% / 45% | Most / 50% / 70% | All / 75% / 90% | All / 85% / 95% | Perfect |
| Knows | Gapples, heal pots, totems, cutting webs | + buffs, shield, axe vs shield, webs, pearls, wind charges, water | + shield timing, shield breaking, safe heals and refills, fire res, strafing off your aim | + S-taps, water clutches, pearl escapes, turtle master, web combos, punishing heals | everything | everything | everything |

Every bot also has a hidden form, like a player's day: a low or high version of its tier (at most 0.45 tiers either
way since 1.1.3), never another tier. It's never shown in game and rolled per server start.

**Stances.** Every time a T0 bot or the Final Boss spawns it rolls a stance, announced at the start of a duel:
**Berserk** (never lets you go: chases, rushes you whenever you eat or drink, never backs off to heal, every hit it can
crit is a crit, and every item trick comes 40% sooner) or **Fortress** (fights from the very edge of reach, S-taps every
hit, always strafes, heals and totems early). Both still fight from the edge of their reach and S-tap: crowding an
opponent and skipping S-taps tested as clearly worse, so "aggressive" means pressure, not standing in your face.

**Bot FFA teaming.** When a third player jumps into a 1v1 between two bots, they only team up on the intruder if both
have that trait (each bot has a 50% chance, rolled per spawn).

**Legends.** A bot in the top 10 of any stat on a kit's leaderboard is a legend: it always comes back to that kit's
FFAs and Rift Royales (when its tier is in the match), with the same name, tier and playstyle. Legends take at most
about 60% of the bot slots, so fresh bots keep arriving and can climb the boards. Half of all bot duels are against a
legend of that kit and tier, if there is one. The Final Boss is never on the boards.

## The mace
Bots use only the techniques their items allow: no wind charges means no launches, no elytra or rockets means no dives,
and so on. Average and worse players barely use a mace; from T3 up it gets more vicious with every tier:

| Tier | Mace techniques |
|---|---|
| T3 | Wind charge at its feet, smash on the way down, pearl catches (rougher and from closer than T1) |
| T2 | + jumps the tick the charge goes off (about 9 blocks instead of 7), steers to where you'll be, smashes at the last tick in reach for the deepest fall (but at once if you could hit it out of the air), rides Wind Burst rebounds into new smashes, Density for big falls and Breach for short ones, webs you before launching, and blocks or cobweb-bubbles your smashes (or hits you out of the air) |
| T1 | + stun slams (axe and mace in the same tick, through a raised shield), breach swaps (sword charge and damage with Breach's armor piercing), clean long-range pearl catches (a pearl at you, then a launch: it lands high above you, still rising), cuts open your cobweb bubble |
| T0 | + a second wind charge just above the ground when a launch would miss, elytra dives (rockets up, dives, chestplate back on a moment before a huge smash) |
| T0 and Boss | Only go up when the smash will land: you're webbed, eating, your shield was just disabled, or they're right next to you. Boss: all of it on the exact tick |

Without wind charges but with blocks, a bot builds a quick tower and drops onto you instead.

**Mace loadout:** a toggle in the duel menu (always on against the Final Boss) adds a Density V / Wind Burst mace, a
Breach IV mace, an elytra and rockets to the kit, for both sides. Bot FFAs can drop maces in the arena instead.

## The Final Boss
It plays perfectly: one-tick reactions, every hit a full-charge crit, perfect shield reads and potions, and the whole
mace arsenal. It falls out of the sky onto its spot at the start, its bar turns red at 60% and white at 30%, and big
smashes shake the ground. Beat it and the whole server hears about it.

## Kits
`dia-smp`, `dia-v2` and `beast`, each with an optional mace loadout, plus `axe` (unenchanted diamond, bow, crossbow,
6 arrows), `smp` (netherite potion SMP) and `vanilla` (crystal PvP: crystals, obsidian, anchors, totems, mace, spear,
elytra). Bots shoot bows and crossbows and fight the axe kit axe-first. With `vanilla` they use crystals and anchors
only inside matches (where the terrain is restored) and only into openings; they do not use the spear, slow falling
setups or invisibility deliberately. Kits use the EssentialsX `kits.yml` line format
(`slot:0 diamond_sword 1 sharpness:5`) in `src/main/resources/carpetf/kits.yml`. Slots: 0-8 hotbar, 9-35 inventory,
36 boots, 37 leggings, 38 chestplate, 39 helmet, 40 offhand. Bots find items by what they are, so any layout works.

## Historical FFA load test
A bot FFA (menu, operators) with a few hundred bots is close to what your client renders in a real big fight: the bots
are real player entities, so you get the same player models, armor, held items, swings, particles, sounds, tab list and
locator bar entries. For a fair number, run a separate server (`./gradlew runServer`) and join it at `localhost`, or
run it on another PC. Watch `/tick query`: below 20 TPS the bots move slower than real players would.

## Build
```
./gradlew build
```
The build also runs the checks that need no server (`./gradlew unitTest`).

## Testing safety and load
- `CARPETF_SAFETY=1`: crash and death in the middle of a match, damaged files, bots with a player's name, effects after a
  respawn, orbs, hooks after changing worlds (`SAFETYTEST` lines).
- `CARPETF_LOAD="500,40,120,arena"` (bots, seconds, radius, `arena` or `open`): how long ticks take with that many bots
  fighting, as one `LOADTEST` line. `arena` tells them where to fight, like a real match. `open` is loose bots among the
  world's animals and monsters. Run it alone, with nothing else busy on the computer.

- `CARPETF_PARITY=1`: 120 bots fight among mobs while the game's own search for the nearest player and the faster one answer the
  same 325,080 questions. One `PARITY` line; any different answer fails.
- `src/test/java/carpetf/vanilla` is a small separate test mod. It knows nothing about F-Bots, so the same test also runs on plain
  Minecraft, and it is never in the JAR. `./gradlew testClasses` builds it; put `build/classes/java/test` and `build/resources/test`
  in front of a dev server's class path. Use a throwaway world.
  - `CARPETF_VANILLA=9000` (ticks): one ordinary player at night, no bots. Counts the mobs that appear, vanish and hunt the
    player (`VANILLA` line). With and without F-Bots the numbers have to agree, apart from chance.
  - `CARPETF_GUESTS=10`: that many players join over the network, read everything the server sends and walk around, next to any
    other test (`GUESTS` line). Needs `online-mode=false` and `white-list=false`, so keep `server-ip=127.0.0.1`.

## Testing what idle bots do
- `CARPETF_ROAM=1`: wandering on a platform and on natural ground (`ROAMTEST` lines).
- `CARPETF_ROYALE="30,5000,1000,40"` (solos, spread, seconds, tick rate): a Royale with bots alone on a server with a Riftlands mod.
  `ROYALETEST` lines every 30 s, and for each bot that stands still what is around it and what it thinks it is doing.
  Run at most two at once: more starve the disk and the watchdog kills them (`max-tick-time=-1` helps).

## Testing bots against each other
Bot-vs-bot tournaments run headless on the dev server (`run/`, a superflat world on port 25599). Each fight is two bots
in a fresh 50 × 50 arena; the server runs as fast as it can and stops when done, printing one `RESULT` line per pairing.

```
CARPETF_TEST="beast:t4-Lt4,boss-t0|dia-smp+mace:boss-Lboss" CARPETF_ROUNDS=40 CARPETF_ARENAS=16 ./gradlew runServer
```

- `kit:a-b,...` pairs, `|` between kits; a `+mace` kit adds the mace loadout.
- `L` before a tier is a **legacy** bot: it plays without the combat-rework techniques (the ones marked `fresh` in
  `Technique`), so `t4-Lt4` measures the rework itself.
- `+flag` after a tier switches a test-only behaviour on for that side (see `Experiments.on` calls), e.g.
  `boss+nostap-boss`; `+f_field_value` overrides one `Skill` number, e.g. `boss+f_timingError_0.5`;
  `+berserk`/`+fortress`/`+nostance` force a stance.
- `CARPETF_TIMEOUT` (seconds of game time, default 300) ends a fight as a draw. `CARPETF_DEBUG=1` logs every hit.
- Test bots all play exactly at their tier (no hidden form). Mace events (launches, smashes, why a flight missed) are
  counted as `COUNT` lines.

For small samples, inspect the counts and uncertainty alongside the score. See [the benchmark notes](BENCHMARKS.md).
