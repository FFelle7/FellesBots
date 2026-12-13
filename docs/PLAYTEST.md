# Calibrating F-Bots tiers against real players

Bot-vs-bot tournaments only show that one tier beats another. They cannot show that a T1 plays like an LT1/HT1
player. This protocol is how to find out. Nothing in the README claims a bot matches a real MCTiers rank until it
has been through this.

## Who

- Players with a known MCTiers tier **in the kit tested** (tiers are per mode: a sword HT2 can be an LT4 in SMP).
  Write down the mode and tier for each tester, plus their usual ping to the server.
- At least 2 testers per tier band you want to calibrate, more for T1/T2 claims.

## Setup

- Server at normal speed: `/tick rate 20`. Never judge feel at 200 TPS.
- Same arena type for every session (a 96x96 built arena, or flat ground) so terrain doesn't decide fights.
- One kit per session: `sword` first (pure mechanics), then `dia-v2` (items and healing).
- Fresh bots for every set (`/pvp` → Fight bots), so the hidden form is re-rolled; log the bot name.
- Optional: `/bot debug <name>` on a second account or the console to record what the bot decided and why.

## Sets

For each tester and each bot tier near the tester's own (one below, same, one above):

1. First to 5 (best of 9) 1v1s. Record the score and each round's winner health (the end-of-round message).
2. After the set, the tester answers:
   - "Which tier did this feel like?" (T5-T1, or "above HT1")
   - "Did it ever do something no human would?" (instant turns, perfect reads, impossible timing; describe it)
   - "What did you exploit, if anything?" (a habit the bot never adapted to)
3. Repeat the set after the tester has played 10 minutes against that bot: did the bot adapt, or did the exploit keep
   working? (OpponentModel only remembers within a fight; a pattern that works every fight is a finding.)

## What counts as calibrated

- A bot tier is "about right" for a human tier if testers of that tier score 40-60% against it over at least 2 sets.
- It is "too strong" or "too weak" outside that range; adjust with the tier numbers in `Tier.java` / `Skill.LATE`
  and re-run the bot-vs-bot ladder so the order between tiers stays intact.
- "Did something no human would" answers are bugs, whatever the score.

## Log template

| Date | Tester | Mode / MCTiers tier | Ping | Bot tier | Bot name | Kit | Score | Felt like | Inhuman moments | Exploit |
|---|---|---|---|---|---|---|---|---|---|---|
