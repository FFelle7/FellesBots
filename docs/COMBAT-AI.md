# F-Bots combat AI: audit, architecture and tier identities (1.1.4, 1.1.5)

## 1.1.6: stabilization (2026-12-04/05)

### Root causes found
- **Tick time**: JFR on the 150-bot load test: `Modes.of` was 15% of all samples (913 of 6,227), mostly string-hash
  lookups in the bot FFA's name set, called for every bot × player pair many times a tick; the 1.1.5 scans multiplied the
  calls. Fixed with a per-tick cache (cleared on any claim, unclaim, add, end, leave).
- **Spacing vetoed attacks**: a committed SPACE objective held the bot back even after its swing charged in reach.
- **Jump resets**: armed in move(), which does not run on ticks spent eating, refilling, routing or on item tricks.
  Event-driven now; executions rose to ~45% of planned. The rest are hits taken in the air (bots spend ~half the fight
  airborne from crit and sprint jumps), which is physically correct. Effect: T2 with the new resets 67% (24 fights).
- **T4 vs T5** (exchange telemetry): T5 is combo-locked (3+ unanswered hits) in ~21-25% of exchanges, every other tier
  1-3%, and leaves only 32-40% of exchanges first (others 60-87%). It loses by getting caught and not resetting, not by
  raw damage. Combo escape (noticing scales with mastery, T5 40%) had no measurable effect (96% vs 92%).
- **T1 vs T2 on dia-v2** (100% in 1.1.5): T2 died while eating in 22 of 31 deaths, was comboed in 22% of exchanges
  (T1 15%) and opened 46% (T1 57%). With 1.1.6 T1 vs T2 is 75-88% across runs.
- **Outnumbered** (dia-v2 factorial, T3 vs 2x T5, matched seeds, 16 fights each): old solo vs old pair 69%, old solo vs
  new pair 19%, new solo vs old pair 63%, new solo vs new pair 38%. The regression is the opponents (the T5s improved);
  the new solo bot handles the new pair better than the old one did (+19). The lone T3 is comboed in 45% of exchanges.

### Failed experiments
- Apple-only heal openings (a spent swing is a window for a potion, an apple needs a real window): lost 3-13 (T2) and
  2-14 (T1) to the old rule; early apples pay off. Kept as `appleonly` flag only.
- Stronger outcome learning (mastery⁴ × 0.7 instead of mastery² × 0.35): no change for the boss (77% vs 79%).
- Patience against retreaters: fires thousands of times, kiting results barely moved (T3 vs kiters 21/38/42/29%).
- Combo escape: no measurable change.

### Kiting
The scripted kiters retreat on the exact weapon cooldown, i.e. a T3 with perfect spacing timing. T3 loses to all
variants (17-42%); T1 beats them 88%. A human T3 kiting with T3 timing would not be this precise; not solved.

### Validation (unseen seeds)
| | sword | dia-v2 |
|---|---|---|
| Boss vs T1 | 77% (48) / 83, 88, 50% (24-32) | 55% (20) |
| T1 vs T2 | 59-81% | 75% (20), 84-88% (16) |
| T2 vs T3 | 83-88% | 75% |
| T3 vs T4 | 81-96% | 75%, 83% |
| T4 vs T5 | 96-97% | 100% |
| T1 vs 2x T5 | | 75% |
| T3 vs 2x T5 | | 30-38% |
Load (150 bots, 20 TPS, nothing else running): with the Modes cache alone avg 14.3 ms, p50 13.2, p95 20.9, p99 33.7, worst 51;
the final release candidate (all 1.1.6 changes) avg 18.0, p50 14.5, p95 33.1, p99 42.3, worst 71.8 (1225 ticks, one run).

## 1.1.5: tactical layer (2026-12-04)

### Architecture
Pipeline per bot tick: **Perception** (opponent's observable state recorded every tick; decisions read it a reaction
time late and extrapolate it by the tier's predict skill) → **OpponentModel** (memory, from 1.1.4) → **TacticalLayer**
(threat/opportunity assessment and scoring of ATTACK, SPACE, PUNISH, BAIT, DISENGAGE, HEAL, REENGAGE, DEFEND,
REPOSITION; mastery-scaled cadence 10 → 2 ticks, choice noise, charge-read error; commitment 8 ticks, hysteresis 0.2,
interrupts on being hit / low health / the opponent's swing clearly spent) → **execution** (the objective shapes movement
and can start a heal; aim and clicks stay in the old melee code) → **outcome telemetry** (objective shares, switches,
exchange openings, whiffs, jump resets). Multi-step: BAIT → PUNISH, DISENGAGE → HEAL → REENGAGE. Behind the TACTICS
technique (all tiers) with `notactics`/`tactics` flags. The old priority chain still runs around it (item tricks,
mace, clutches); the layer took over movement intent and the heal decision first.

Not built: utility scoring for item tricks (pearls, potions other than healing, crystals, mace), terrain-aware
repositioning, planning over more than two steps, learning across fights.

### Progressive mastery
`Skill.mastery` T5 0, T4 .25, T3 .5, T2 .75, T1 .9, boss 1. Cooldown spacing is now known from T4 (was boss only) and
executed with mastery-scaled timing reads and distance judgement; first hit is known from T5 with less anticipation;
lapses (sloppy moments) follow the research notes' mistakes-per-30-s by tier.

### What the measurements showed (sword unless noted)
- Kiting (scripted T3 that backs off whenever its swing isn't ready): T3 won 8-17% in 1.1.4; 13-50% across five 1.1.5
  runs (unstable). The kiter is a T3 with perfect spacing; T1 beats it 88-100%. Not solved for T3.
- T4 vs T5 (traces): per fight T4 lands 15.4 hits at 10.0 damage, T5 12.1 at 8.7 (68% of T4's output); T5 spent 39% of
  the fight closer than 2.5 blocks. In a ~15-hit race a consistent 30% efficiency gap decides nearly every fight. First
  hit is the single most valuable technique (a T2 without it loses 0-24); making it progressive lifted T5's damage
  105 → 121-128 and T4 vs T5 from 100% to 96-100%. Lapses did not add enough variance.
- Ablations (T2 vs T2 without one technique, sword): first hit 100%, S-tap 29% (it fought the layer; fixed → 50%),
  jump read 29% (harmful, demoted), sprint hits / trade back / jump reset / crits / whiff punish 46-63% (no effect).
  Boss without crits loses 92%; boss without jump resets is better (67%).
- Jump resets: only 23-49% of planned resets execute (entity tick order: knockback already lifted the bot). Open.
- dia-v2 cobwebs: routine webbing was a net loss at T1-T3 (no-web bot won 87/75/56%); context webs still lost; with the
  layer, T3+ place no offensive webs (A/B vs routine: T1 75%, T2 65%, T3 55%); T4/T5 keep spamming them (a beginner
  habit, and keeping it restores 2v1 balance against T5s).
- Outnumbered (sword): the layer raises the lone bot's damage (boss 164 vs 147) but not its wins (0-4%). dia-v2 T3 vs
  2x T5: layer on 55%, off 30%, off with routine webs 5%.
- Overextension punish (T2+) fires 139-271 times per run; effect 50-59% (neutral to slightly positive).
- Boss vs T1 fell from 81-88% (1.1.4) to 53-69% on sword once T1 had spacing at mastery 0.9; dia-v2 75%. The boss's
  remaining edges are zero lapses, 1-tick reactions, perfect aim, crits on exact timing. Not at the 90% target.
- Final dia-v2 (20-24 fights, unseen seeds): boss vs T1 75%, T1 vs T2 100%, T2 vs T3 80%, T3 vs T4 83%, T4 vs T5 96%,
  T1 vs 2x T5 79%, T3 vs 2x T5 46% (1.1.4: 96% / 83%; T5 got better: first hit, deliberate clicks).
- Final sword (32 fights, unseen seed): boss vs T1 53-69%, T1 vs T2 81%, T2 vs T3 75-91%, T3 vs T4 94-97%, T4 vs T5
  96-100%. Regression: border 5/5, zones 10/10, PvP bot FFA 19/19, skill tests clean.
- Load, 150-bot FFA at 20 TPS (nothing else running): 1.1.4 avg 20.3 / p95 31.2 / p99 46.2 / max 58 ms;
  1.1.5 avg 22.7 / p95 39.4 / p99 53.2 / max 78 ms.



## 1.1.4 combat audit · 2026-12-04

The results below come from bot tournaments unless otherwise stated. For human calibration, see the [playtest protocol](PLAYTEST.md).

## 1. Audit of 1.1.3

### How the brain decides

`BotBrain.tick()` is a priority chain, not a planner: water clutch → Royale retreat → mace defence → the running action
→ emergencies (webs, blocks, fire) → mace launches → item tricks (offhand, heal, buffs, crystals, webs, bows, pearls)
→ long-distance travel → aim → route → melee. Whatever fires first wins the tick. There was no memory of the opponent
beyond a few fields (last swing, last item swap), no estimate of anything the bot can't see, and healing was "health
under a fixed number and the target more than 4 blocks away".

### What actually separates tiers (measured)

Sword, T2 vs T2 with one number worsened, 24 fights (control T2 vs T2: 15-9):

| Worsened | Normal T2 wins | |
|---|---|---|
| reaction 7 ticks | 23-1 | huge |
| late on 90% of swings | 21-3 | huge |
| aim noise 6° | 20-4 | real |
| no strafing | 19-5 | real |
| no S-taps, worse tracking | 18-6 | moderate |
| fewer W-taps | 17-7 | small |
| spacing, jump resets | 15-9, 13-11 | none |
| no crits at all | 11-13 | none |
| slower mouse | 10-14 | none |

So aim and reactions do matter, in a mechanics kit. They looked useless earlier because those tests were on dia-v2's
bottom tiers, where item use and healing decide fights (T5 with slower items: T3 vs 2x T5 6-18 → 14-10; worse aim on
T5: no change).

Why aim noise matters less than one would think: the crosshair wander settles at about 0.76 × aimError, and a player
hitbox at 3 blocks is ±5.7° wide and ±17° tall. Random noise almost never misses at melee range, which is true for
real players too; real misses come from losing a strafing target and from swinging at the wrong range.

### Things that were wrong

- **Nobody whiffed.** Bots only clicked with the crosshair on the target: hit rate 96-100% at every tier. Real players
  misjudge reach constantly, and whiff punishing (a core technique) had nothing to punish.
- **Hidden information.** Focus fire and totem-pop reading used the opponent's exact health, which vanilla shows to
  nobody. (Shield cooldown reads remain: a disabled shield is visible and audible; small leak when a third player did it.)
- **The boss was not much better than T1** (56% on sword): T1 was already near-perfect mechanically, and the boss's
  only extras were zero errors. Its stance (berserk/fortress) changed nothing measurable; it hunted crits that, for these
  bots, don't pay.
- **Elite techniques off.** Cooldown spacing existed behind test flags only; hit-select, combo break, crit deflect,
  counter-strafe are "experimental" (measured worse or neutral when added alone).
- **Within-tier "form"** made bots play up to two tiers off (fixed in 1.1.3, now ±0.45).
- **Tier knowledge was flat:** nearly every combat technique unlocked at T4, so T3 and T4 fought alike and the T4/T5
  step was the only knowledge step. Split test: T3 vs T4 is purely numbers (T4 with T3's numbers: 46%); T4 vs T5 needs
  both numbers and knowledge (T5 with either alone still loses 23-1).
- **Bot-only blind spots** (scripted human styles): a spam-clicking T5 beats a normal T5 75%, and a kiting T3 (backs off
  whenever its swing isn't ready) beats a normal T3 83%. T1 beats all scripted styles 96-100%.

## 2. Architecture added

- **Perception / opponent model** (`OpponentModel`): per opponent, from what the bot saw: estimated health (hits it
  landed, heals it watched, time out of combat), whiffs, what they do after being hit (jump, shield, back off), the
  health they heal at, whether they eat in reach. Faded memory sized by tier (T5 ~1 event … boss ~48), as the research
  notes' "pattern memory". Replaces every exact-health read.
- **Telemetry** (`Telemetry`, test only): swings, hits, whiffs, crits, sprint hits, combo hits, time at each distance,
  eating, webbed, hits taken while eating, ready-but-idle ticks. `python tools/telemetry.py <log>`.
- **Skill tests** (`SkillTests`, `CARPETF_SKILLS=1`): single decisions per tier (unsafe heal, heal opening).
- **Harness**: uneven sides (`t4-2t5`), seeded and mirrored personalities (`CARPETF_SEED`), scores with 95% Wilson
  intervals (draws count half), `nums_tX` / `tech_tX` to separate numbers from knowledge, scripted styles (`spam`,
  `kite`, `critall`).
- **Debug** (`/bot debug <name>`): once a second what the bot is doing, its target, distance, health, charge and what
  it believes about the opponent; tactical notes (whiff punished, shield read, heal opening) as they happen.

Not done (honest): the tick is still a priority chain. A full utility layer that scores every action each decision,
a separate perception delay queue for every stimulus, and a planner for multi-step sequences were not built; the
opponent model and the opportunity checks were added inside the existing chain instead.

## 3. Techniques added or moved (see `technique-matrix.md` for all 78)

| Technique | Tier | What | Measured |
|---|---|---|---|
| COOLDOWN_SPACING | T0/boss | step in when its swing is ready and theirs visibly isn't; hold outside their reach the other way | boss vs T1 56% → 81-88% |
| WHIFF_PUNISH | T3+ | they swung at air: step in for the free hit | rare vs bots (few whiffs above T4), for humans and low tiers |
| SHIELD_READ | T2+ | seen shielding after hits: axe out first | dia-v2/axe kits |
| JUMP_READ | T2+ | seen jumping after hits: sprint-hit them out of it | |
| HEAL_TIMING | T2+ | heals a little early in a visible opening | skill test: T2 11/12, T1/boss 12/12, T3-T5 0/12 |
| FOCUS_FIRE, LINE_UP | T4+ | outnumbered: one target, keep the second behind it | T4 vs 2x T5 1-39 → 13-27 (sword) |
| reach misjudgement | T5-T1 | clicks just out of reach sometimes (T5 25%, T1 2%) | T5 hit rate 75-84%, T4 89-94% |
| SPRINT_HITS | now T5 | beginners sprint and sometimes reset | |
| READ_AIM, TRADE_BACK, S_TAP, PRE_JUMP_CRIT, SMART_CRIT | now T3 | were T4 | |

## 3b. Results, 1.1.3 → 1.1.4

Seeded, mirrored personalities; score = wins + half draws; [95% interval]. Validation seeds were never used for tuning.

**Sword** (40 fights each, validation seed 123; 1.1.3 baseline seed 1, 32 fights):

| | 1.1.3 | 1.1.4 | Target |
|---|---|---|---|
| Boss vs T1 | 56% [39-72] | 88% [74-95] (other seeds 80%, 70%) | 90-98% |
| T1 vs T2 | 78% | 80% [65-90] | 65-80% |
| T2 vs T3 | 88% | 75% [60-86] | 70-85% |
| T3 vs T4 | 81% | 90% [77-96] | 70-85% |
| T4 vs T5 | 100% | 100% [91-100] | 75-90% |
| T1 vs T5 | 100% | 100% | dominant |
| T2 vs T2 control | 41% | 55% | 50% |
| T5 vs spam-clicking T5 | 25% | 65% | |
| T3 vs kiting T3 | 17% | 8% | (unfixed) |

**dia-v2** (24-32 fights, 20-minute limit, validation seeds 124-126; 1.1.3 numbers from the 1.1.3 runs):

| | 1.1.3 | 1.1.4 |
|---|---|---|
| Boss vs T1 | 92% (22-2) | 96% (23-1) |
| T1 vs T2 | 67% | 75% (15-5, 4 draws) |
| T2 vs T3 | 63% | ~64% (66% / 64% / 61%) |
| T3 vs T4 | 92% | 71% [51-85] |
| T4 vs T5 | 100% | 100% |
| T1 vs 2x T5 | 96% | 96% |
| T3 vs 2x T5 | 75% | 83% |
| T2 vs 2x T4 | 0% | 4% |

**Skill tests** (12 trials per tier): heal opening used T5 0, T4 0, T3 0, T2 12, T1 12, boss 12; unprotected eat with
an opponent in reach T5-T2 0, T1 1, boss 0. Hit rate (telemetry): T5 87%, T4 94%, T3+ ~100%.

**Load** (150-bot endless bot FFA, 60 s): 1.1.2 17.7 ms/tick, 1.1.4 ~21 ms/tick (+19%).

**Regression**: border 5/5, zones 10/10 (one test's "inside" updated to the real wall), PvP bot FFA 19/19, PvP perf 2/2.

## 4. Experiments that failed (kept off)

- Stopping to eat when webbed with an enemy in reach: 2-22, 3-20, 5-19 against the same tier (never heals).
- Discipline (careful refills) for T2 on dia-v2: 8-12. Slower items / fewer crits on T3: no change.
- Weakening T5 by any single number (reaction, consistency, aim, strafing, misjudgement, crits, charge): T4 still 24-0.
- Steep "every tier beats two of the tier below" table: one-tier 2v1s 0-1/20; needs about two tiers of skill.
- Cooldown spacing at T1: T1 vs T2 97%, boss vs T1 69%, so it stays the boss's edge.
- Slowing T2's reaction to the research notes' 3 ticks: no effect on dia-v2 (T2 vs T3 64% with 2 ticks, 66% with 3).
- Whiff punish barely fires against bots (T3+ rarely whiff); it can't be judged bot-vs-bot.

## 4b. Remaining weaknesses per tier

- T5: loses every sword 1v1 to T4 (needs both numbers and knowledge to close, see audit); heals very late on dia-v2.
- T4: knows the fundamentals but no reads; struggles against kiting.
- T3: loses ~90% to a kiting T3 (backs off whenever its swing isn't ready): a human exploit left open.
- T2: only ~64% against T3 on dia-v2 (items decide those fights); no tier wins 2v1 against the tier right below.
- T1: ~78% against the boss across seeds on sword (target 90%+ reached only on one seed); never adapts across fights.
- Boss: still loses 2v1 to two T2s on sword; its edge is cooldown spacing, perfect timing and reads, not deeper planning.

## 5. What remains from the research notes

- Utility scoring over all actions, soft-choice by tier, explicit tactical plans with commitment/interruption rules.
- A perception delay queue for every stimulus (reaction is still per decision, not per observation).
- Kit-specific brains (UHC resource value, Pot inventory throughput, NethOP durability, crystal geometry search for D-taps,
  mace vertical planner improvements); the existing mace and crystal code was not reworked.
- Learning across fights (the model forgets at the end of each fight).
- Per-mode T1 specialist profiles; LT/HT halves are only the ±0.45 hidden form.
- Exploit flags by game version (attribute swapping is not implemented at all).
- Ping: bots have zero network delay; humans fight with 30-150 ms. Not modelled.
