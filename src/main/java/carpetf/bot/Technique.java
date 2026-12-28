package carpetf.bot;

/**
 * Something a player has to know to do at all. Worse tiers know fewer of these; how well a known technique is
 * executed comes from the numbers on {@link Tier}.
 */
enum Technique {
    // Every tier: the basics.
    GAPPLE(Tier.T5),
    HEAL_POTION(Tier.T5),
    TOTEM(Tier.T5),
    CUT_WEB(Tier.T5),
    PILLAR(Tier.T5),
    DIG(Tier.T5),

    // Every tier, including untrained players (T5): the basics anyone picks up.
    /**
     * Sees the opponent coming and clicks as they enter reach, instead of reacting to it: reaction time is for
     * surprises, not for an approach you watched. Worse players still click a little late.
     */
    // 1.1.5: from T5 (was T4), with less anticipation at T5. Ablation (sword): a T2 without it loses 0-24.
    FIRST_HIT(Tier.T5, true),
    /** Strength and speed potions when they run out. */
    BUFF_POTIONS(Tier.T5),
    /** Raising the shield after getting hit, so the next hit is blocked. */
    SHIELD(Tier.T5),
    /** Switching to the axe against a raised shield. */
    AXE_VS_SHIELD(Tier.T4),
    /** Wind charges to knock a target back from range. */
    WIND_CHARGE(Tier.T5),
    /** Cobwebs on the target's feet. */
    COBWEB(Tier.T5),
    /** Ender pearls at a far-away target. */
    PEARL_CHASE(Tier.T5),
    /** Water out of a web or onto a fire. */
    WATER(Tier.T5),
    /** XP bottles on mending gear between fights. */
    XP_REPAIR(Tier.T4),
    /** Wind charges from breeze rods, in the inventory crafting grid (and pressure plates from wood, for PLATE_WEB). */
    CRAFTING(Tier.T4),
    /**
     * 1.1.7: the target stands in water, where a cobweb washes straight away: a pressure plate on its feet first (it
     * pushes the water out, and water can't wash it), then the cobweb on top of the plate, at head height, where it
     * stays (vanilla 26.3, probed headlessly). Plates are crafted from logs or planks at a refill. Off with "noplateweb".
     */
    PLATE_WEB(Tier.T4, true),

    // Every tier too (these used to start at T3).
    /** Reading the opponent's swing rhythm and raising the shield just before the next hit lands. Never against an axe. */
    SHIELD_TIMING(Tier.T4),
    /** An axe disables a raised shield whatever its charge, so click the moment it's in hand instead of waiting. */
    SHIELD_BREAK(Tier.T4),
    /** Healing and buffing when knocked away rather than mid-combo, and backing off while eating. */
    SAFE_HEAL(Tier.T4),
    /** Opening the inventory only when nobody is close, and closing it the moment it gets hit. */
    SAFE_REFILL(Tier.T4),
    /** Keeping fire resistance up against a fire-aspect weapon. */
    FIRE_RESISTANCE(Tier.T4),
    /** A wind charge at its own feet to launch away when low. */
    WIND_ESCAPE(Tier.T4),
    /** Strafes away from where the opponent's crosshair is, so they keep having to chase it. */
    READ_AIM(Tier.T4),
    /**
     * Hit back straight away when hit (hit selecting): a sprint hit thrown while being knocked back cuts your own
     * knockback, and it lands before you fly out of reach. Never waits to crit while drifting out of reach.
     */
    TRADE_BACK(Tier.T4, true),
    /** Holds W into the next swing so it lands as a sprint hit with full knockback, keeping the combo going. */
    // 1.1.4: from T5 (was T4). Beginners sprint and sometimes reset it (research notes); T4 vs T5 was 100% without it.
    SPRINT_HITS(Tier.T5, true),

    /**
     * Knows where the lava and the drops are: never backs or strafes toward one, circles so its back is to open ground,
     * and steps sideways around a hazard instead of freezing at its edge (a frozen player is easy to knock in). Tested
     * on a void-ringed island (beast+void): T2 vs T2 without it 34-6 (void deaths 7 vs 29), T2 vs legacy T2 40-0.
     */
    HAZARD_SENSE(Tier.T4, true),

    /** Drawing a bow or loading and firing a crossbow at a target out of melee reach. */
    ARCHERY(Tier.T5),
    /** End crystals on obsidian beside the target, set off with a hit (all tiers, scaling sharply in speed & smarts). */
    CRYSTAL(Tier.T5),

    // Average players (T4) and better.
    /** A respawn anchor beside the target, charged with glowstone and set off. */
    ANCHOR(Tier.T4),
    /** Knockback sword hit into an immediate air-crystal beneath the launched opponent, preferring feet cover. */
    HIT_CRYSTAL(Tier.T3, true),
    /** Pre-places crystals during i-frames, chains multiple crystals & anchor-to-crystal combos, and double-hands totems. */
    CHAIN_CRYSTAL(Tier.T2, true),
    /** Hijacks enemy crystals, blocks own feet before anchor blasts, and runs fast hotbar crystal flicks. */
    COUNTER_CRYSTAL(Tier.T1, true),
    /** Frame-exact 1-tick obsidian/crystal/anchor chains and double-pop timing. */
    PERFECT_CRYSTAL(Tier.T0, true),
    /** Backing off right after a hit so the opponent can't trade back. */
    S_TAP(Tier.T4),
    /** Jumping before the cooldown is back, so the crit lands the moment it is. */
    PRE_JUMP_CRIT(Tier.T4),
    /** Water bucket placed just before landing from a deadly fall. */
    WATER_CLUTCH(Tier.T4),
    /** Ender pearl away from the target when low. */
    PEARL_ESCAPE(Tier.T4),
    /** Turtle master when low in close combat. */
    TURTLE_MASTER(Tier.T4),
    /**
     * Circles the opponent until the lava or the drop is behind them: knockback goes the way the attacker faces, so
     * every sprint hit from the far side pushes them toward it. Off unless a test bot has +push: it made no difference
     * (tested: beast+void T2 vs T2 without it, 20-20), the circling costs as many hits as it gains.
     */
    HAZARD_PUSH(Tier.T4, true),
    /** Only crits on a webbed target: it can't be knocked away anyway. */
    WEB_COMBO(Tier.T4),
    /** An opponent eating or drinking is slow and can't block: rush them instead of healing or refilling too. */
    PUNISH_HEALING(Tier.T4),
    /**
     * Crits only when the opponent can't punish the jump (webbed, eating, shield just disabled, looking away, already
     * airborne, sword not charged, or point blank); otherwise sprint hits from the edge of reach. Crit spam is easy to
     * read and a sprint hit knocks a jumping player away.
     */
    SMART_CRIT(Tier.T4, true),
    /**
     * Needs to eat with the opponent close: webs itself in first (feet, then head) and eats inside. Nobody can click
     * through a cobweb, so the apple goes down without crits landing on it. Off unless a test bot has +bubbleheal:
     * against anyone who cuts bubbles it backfires, the cut head web leaves it stuck in the feet one for crits (tested:
     * T2 with it vs without, 0-7, 33 draws).
     */
    BUBBLE_HEAL(Tier.T3, true),
    /** The opponent hides in a cobweb bubble: washes it away or cuts it open instead of whiffing at the web. */
    CUT_BUBBLE(Tier.T4, true),
    /**
     * Webs an eating opponent's feet: it can't back off, can't be knocked out of reach, and every hit crits (tested:
     * T2 with it vs without wins 7-3 with 30 draws in dia-smp; with the rest of this batch, decisive fights went up).
     */
    PUNISH_WEB(Tier.T4, true),
    /**
     * Doesn't bite on shield baits: a shield that just went up may drop again before an axe gets there, and the swap
     * throws away the sword's charge. It keeps the charged sword until the shield has stayed up a moment (with AXE_BAIT
     * and DISABLE_FOLLOW_UP, tested: T2 vs T2 without the three, 5-2 with 33 draws in dia-smp: small, kept).
     */
    BAIT_PROOF(Tier.T3, true),
    /**
     * Sees the opponent swap weapons (to the axe against its shield, say): the swap reset their charge, so it drops the
     * shield and hits them before they can swing.
     */
    AXE_BAIT(Tier.T4, true),
    /** After the axe click that disables a shield: straight back to the sword and in for the crit, no S-tap. */
    DISABLE_FOLLOW_UP(Tier.T4, true),

    // The mace, for anyone carrying one. It gets more vicious with every tier from T4 up.
    /** A wind charge at its own feet, then a smash on the way down. */
    MACE_LAUNCH(Tier.T5),
    /** Jumps the tick the wind charge goes off, for a launch several blocks higher. */
    JUMP_LAUNCH(Tier.T4),
    /** Steers through the air to where the target will be, and smashes at the last tick in reach for the deepest fall. */
    MACE_LEAD(Tier.T4),
    /** Smashes at once instead of waiting for the deepest tick when the target could hit it out of the air. */
    SAFE_SMASH(Tier.T4, true),
    /**
     * The target is webbing itself in under the dive: smash at once if the head web isn't up yet, else come down
     * beside the bubble instead of into it (a web eats the fall), ready to cut it open. Off unless a test bot has
     * +bubbledive (tested: dia-smp+mace T2 with it vs without, 14-21: the early smash is weaker and lands no more often).
     */
    BUBBLE_DIVE(Tier.T3, true),
    /** Rides each Wind Burst rebound straight into the next smash. */
    WIND_BURST_POGO(Tier.T4),
    /** The Density mace for big falls, the Breach mace for short ones. */
    MACE_SWITCH(Tier.T4),
    /** Webs the target first: it can't run from the smash. */
    WEB_SLAM(Tier.T4),
    /** Against an incoming smash: a shield timed for the impact, or a cobweb bubble the diver can't hit through. */
    MACE_DEFENSE(Tier.T4),
    /** Predict a diver's landing and place a web there before the smash. */
    LANDING_WEB(Tier.T3, true),
    /** Against a raised shield: an axe hit and a mace smash in the same tick, so the shield is down when the smash lands. */
    STUN_SLAM(Tier.T3),
    /** Hits with the sword and swaps to the Breach mace in the same tick: sword damage, Breach armor piercing. */
    BREACH_SWAP(Tier.T3),
    /**
     * An ender pearl at the target, then a wind charge at its feet: the pearl lands it high above the target, still
     * rising. T3 and T2 throw it rougher and launch later than T1 and up.
     */
    PEARL_CATCH(Tier.T4),
    /**
     * Only launches for a smash that will land: the target webbed, eating, shield just disabled, or right next to it.
     * A whiffed launch hands the opponent free hits.
     */
    SURE_SMASH(Tier.T1, true),
    /** A second wind charge just above the ground to bounce back up when the first launch would miss. */
    DOUBLE_LAUNCH(Tier.T1),
    /** Rockets up on an elytra, dives at the target and swaps the chestplate back on just before a huge smash. */
    ELYTRA_DIVE(Tier.T1),
    // Top-tier melee (T2 and up), the reads that separate the best from good players. Experimental until measured.
    /** Jump-resets only when its own swing won't be back in time; otherwise stays grounded to sprint-hit back. */
    SMART_JUMP_RESET(Tier.T2, true, true),
    /** Hit twice in a row without answering: strafes out of the opponent's crosshair line to break the combo. */
    COMBO_BREAK(Tier.T2, true, true),
    /** Hit-select: answers a hit at once with a sprint hit (less knockback taken, the combo changes hands). */
    HIT_SELECT(Tier.T2, true, true),
    /** Crit-deflect: knocks an opponent who is jumping in for a crit out of it with a sprint hit. */
    CRIT_DEFLECT(Tier.T2, true, true),
    // Web and water play (researched SMP / UHC techniques).
    /** Webbed and low with the opponent close: webs its own head so no hit gets through, and heals inside. */
    WEB_BUBBLE(Tier.T3, true),
    /** The shield just got disabled: a web on them now, while they can't block the follow-up. */
    STUN_WEB(Tier.T3, true),
    /** A target pinned against a wall can't be knocked out of a combo: crit it and web it there. */
    WALL_COMBO(Tier.T3, true),
    /** The opponent holds a cobweb: stay out of their placing reach until its own swing can punish the attempt. */
    WEB_READ(Tier.T3, true),
    /** Takes the water they poured to wash out of a web (pouring its own into it first for an empty bucket). */
    BUCKET_DRAIN(Tier.T2, true),
    /** Hops onto a block of its own when the opponent pulls out a cobweb close by. */
    WEB_HOP(Tier.T2, true),
    /** Flips strafe direction just before its own swing is back, so the opponent's crosshair trails the wrong way. */
    COUNTER_STRAFE(Tier.T1, true, true),
    // Top-tier SMP play (T1 and up).
    /**
     * Sees the opponent's totem pop (1 health, the one totem gone): webs them at once and goes all in. Tested: T1 with
     * it vs without 22-17 in dia-smp (small, kept). Topping up with apples whenever the opponent couldn't punish it
     * lost 14-24, so that one isn't here.
     */
    TOTEM_PUNISH(Tier.T1, true),

    // Outnumbered fights (1.1.2). Measured, sword kit, 40 fights: T4 against two T5s 1-39 without either, 12-28 with
    // focus fire, 14-26 with both; line-up also evened the damage a lone T1 trades with two T2s (152 dealt / 154 taken
    // instead of 125 / 159).
    /** With several enemies close, hits one (the weakest in reach) until it's down instead of whoever hit it last. */
    FOCUS_FIRE(Tier.T4, true),
    /** Circles to the far side of its target from the next enemy, so that one is stuck behind it. */
    LINE_UP(Tier.T4, true),

    // Reading the opponent (1.1.4, see OpponentModel). Each one acts only on what the bot has seen this opponent do.
    /** They swung at air: their weapon is uncharged for a moment, so step in and hit. */
    WHIFF_PUNISH(Tier.T3, true),
    /** They raise a shield after being hit: have the axe out before it goes up. */
    SHIELD_READ(Tier.T2, true),
    /** They jump after being hit (to crit back): sprint-hit them out of the jump. */
    // 1.1.5: experimental again. Ablation (sword, T2 vs T2): with it 29% (7-17) against the same bot without it; it
    // only switches crit-deflects on, which lose on their own.
    JUMP_READ(Tier.T2, true, true),
    /** Heals in an opening it can see (their swing just spent, they're eating or webbed), not only at a fixed health. */
    HEAL_TIMING(Tier.T2, true),
    /**
     * Cooldown spacing: never walk into their reach with its own swing empty; hold at the edge of their reach and arrive
     * just as it charges. 1.1.4 gave it to the boss only; 1.1.5 makes it progressive from T4 (TacticalLayer SPACE,
     * quality from Skill.mastery). It is the counter to kiting.
     */
    COOLDOWN_SPACING(Tier.T4, true),
    /** 1.1.5: the tactical decision layer (every tier; how well it is used is Skill.mastery). */
    TACTICS(Tier.T5, true),
    /** Step to the edge of their reach to draw a swing, step out, punish the whiff (seen them swing early). */
    BAIT(Tier.T2, true),
    /** They close in while their swing is visibly still recharging: step in and hit first (TacticalLayer PUNISH). */
    OVEREXTEND_PUNISH(Tier.T2, true),

    /** Put the crosshair on the near face when a centre ray would miss at the edge of reach. */
    EDGE_AIM(Tier.T2, true),
    /** Brake a dive before overshooting, and strike before a moving target leaves the landing area. */
    DIVE_INTERCEPT(Tier.T2, true),
    /** Take a contested swing a tick early, save full damage for uncontested hits. */
    TEMPO_HIT(Tier.T2, true),
    /** Close on the opponent's recovery without walking into a charged trade. */
    INTERCEPT(Tier.T1, true),
    /** Let a rushing opponent take the last step into a charged first hit. */
    STOP_HIT(Tier.T0, true),
    /** Time a sprint jump to descend into contact, or brake early against a close rush. */
    COUNTER_ENTRY(Tier.BOSS, true);

    final Tier from;
    /** Added in the combat rework; bot-vs-bot tests turn these off for "legacy" bots to compare against. */
    final boolean fresh;
    /** Still being tried out: only "experimental" test bots know it. */
    final boolean experimental;

    Technique(Tier from) {
        this(from, false);
    }

    Technique(Tier from, boolean fresh) {
        this(from, fresh, false);
    }

    Technique(Tier from, boolean fresh, boolean experimental) {
        this.from = from;
        this.fresh = fresh;
        this.experimental = experimental;
    }
}
