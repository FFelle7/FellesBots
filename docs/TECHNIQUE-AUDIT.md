# Technique audit (F-Bots 1.1.5)

Evidence levels: **measured** (bot-vs-bot ablation or A/B), **skill-tested** (SkillTests), **fixed / redesigned / demoted** (changed after measurement), **code-reviewed** (read, not measured: mostly kit-specific item techniques on kits not tested this round: mace, crystal, anchors, UHC/pot items). Nothing here is validated against humans.

| Technique | From | Evidence | Finding | Counter |
|---|---|---|---|---|
| `GAPPLE` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `HEAL_POTION` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `TOTEM` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `CUT_WEB` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `PILLAR` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `DIG` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `FIRST_HIT` | T5 | measured | Most valuable sword technique: T2 without it loses 0-24. 1.1.5: progressive from T5 (T5 anticipates 2 ticks, others 3). | Counter: cooldown spacing (arrive charged at their reach edge). |
| `BUFF_POTIONS` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SHIELD` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `AXE_VS_SHIELD` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `WIND_CHARGE` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `COBWEB` | T5 | redesigned | Routine webbing every 4 s was a net loss on dia-v2: the same bot without it won T1 87%, T2 75%, T3 56%. Context webs also lost (40%). 1.1.5: no offensive webs with the tactical layer; escape techniques kept. | Counter: draining/hopping/cutting webs (kept). |
| `PEARL_CHASE` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `WATER` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `XP_REPAIR` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `CRAFTING` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SHIELD_TIMING` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SHIELD_BREAK` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SAFE_HEAL` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SAFE_REFILL` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `FIRE_RESISTANCE` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `WIND_ESCAPE` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `READ_AIM` | T4 | code-reviewed | Strafing away from the crosshair. Strafing as a whole matters (no strafing: 19-5). |  |
| `TRADE_BACK` | T4 | measured | Neutral at T2 (54%). |  |
| `SPRINT_HITS` | T5 | measured | No measurable effect alone at T2 (46%); now from T5 (beginners sprint). | Counter: jump resets/S-taps reduce the knockback it buys. |
| `HAZARD_SENSE` | T4 | measured earlier | Void island test 1.0.x: 34-6 / 40-0. |  |
| `ARCHERY` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `CRYSTAL` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `ANCHOR` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `S_TAP` | T4 | fixed | 1.1.4 S-tapped after every hit, which fought the tactical layer's spacing (T2 without S-taps won 17-7). 1.1.5: with the layer, only while the objective is SPACE; now neutral (50%). | Counter: rushers who follow the step back. |
| `PRE_JUMP_CRIT` | T4 | measured | See SMART_CRIT. |  |
| `WATER_CLUTCH` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `PEARL_ESCAPE` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `TURTLE_MASTER` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `HAZARD_PUSH` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `WEB_COMBO` | T4 | code-reviewed | Crits on webbed targets; still active when the opponent webs itself or is webbed by others. |  |
| `PUNISH_HEALING` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SMART_CRIT` | T4 | measured | Crits gated to safe moments. Crits overall: no effect at T2 (58% with none), but the boss without crits loses 2-22: crits only pay with perfect timing. |  |
| `BUBBLE_HEAL` | T3 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `CUT_BUBBLE` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `PUNISH_WEB` | T4 | redesigned | Part of offensive webbing; off with the tactical layer (see COBWEB). |  |
| `BAIT_PROOF` | T3 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `AXE_BAIT` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `DISABLE_FOLLOW_UP` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `MACE_LAUNCH` | T5 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `JUMP_LAUNCH` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `MACE_LEAD` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SAFE_SMASH` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `BUBBLE_DIVE` | T3 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `WIND_BURST_POGO` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `MACE_SWITCH` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `WEB_SLAM` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `MACE_DEFENSE` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `STUN_SLAM` | T3 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `BREACH_SWAP` | T3 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `PEARL_CATCH` | T4 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SURE_SMASH` | T1 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `DOUBLE_LAUNCH` | T1 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `ELYTRA_DIVE` | T1 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `SMART_JUMP_RESET` | T2 | experimental | Off. Jump resets in general: only 23-49% of planned resets execute (entity tick order: the knockback already lifted the bot); ablation neutral at T2, boss better without (67%). Open issue. |  |
| `COMBO_BREAK` | T2 | experimental | Off (measured worse earlier). |  |
| `HIT_SELECT` | T2 | experimental | Off (measured worse earlier). |  |
| `CRIT_DEFLECT` | T2 | experimental | Off (measured worse earlier; JUMP_READ enabling it was harmful). |  |
| `WEB_BUBBLE` | T3 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `STUN_WEB` | T3 | redesigned | As PUNISH_WEB. |  |
| `WALL_COMBO` | T3 | redesigned | Web part off with the layer; crit-in-wall part still active. |  |
| `WEB_READ` | T3 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `BUCKET_DRAIN` | T2 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `WEB_HOP` | T2 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `COUNTER_STRAFE` | T1 | experimental | Off. |  |
| `TOTEM_PUNISH` | T1 | code-reviewed | Not measured in 1.1.5 (no ablation on its kit this round). |  |
| `FOCUS_FIRE` | T4 | measured | T4 vs 2x T5 1-39 -> 12-28 (sword, 1.1.3). |  |
| `LINE_UP` | T4 | measured | Small: 12->14 of 40; evens damage traded in 2v1s. |  |
| `WHIFF_PUNISH` | T3 | measured | 63% (slight, within noise). Rare vs bots, meant for humans and low tiers. |  |
| `SHIELD_READ` | T2 | not yet measured | dia-v2 ablation was cut short. |  |
| `JUMP_READ` | T2 | demoted | Harmful: T2 with it 29% vs without. Enables crit-deflects, which lose on their own. Experimental again. |  |
| `HEAL_TIMING` | T2 | skill-tested | Heal-opening scenario: T2 11/12, T1 12/12, boss 12/12; T3-T5 0/12. |  |
| `COOLDOWN_SPACING` | T4 | redesigned | Boss-only in 1.1.4; 1.1.5 progressive from T4 via TacticalLayer SPACE with mastery-scaled timing reads (T4 .25 .. boss 1). Fixes kiting from 8-17% to 29-50%. | Counter: perfect spacing (a kiter) still beats lower mastery; T1+ beat it 100%. |
| `TACTICS` | T5 | new | Utility decision layer, mastery-scaled. T3 with it vs without 59-71%; T1 54% (neutral). |  |
| `BAIT` | T2 | new, unproven | Fires almost never vs bots (they rarely whiff above T4): 0-6 decisions per run. Needs human testing. |  |
