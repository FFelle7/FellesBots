package carpetf.bot;

import net.minecraft.util.Mth;

/**
 * One bot's actual skill: its {@link Tier} shifted by its hidden {@link Form}, blended between the neighbouring
 * tiers. A boosted T2 plays somewhere between T2 and T1. Forms never reach the Final Boss: it always plays exactly
 * at its own level. The fields mean the same as on {@link Tier}.
 */
public final class Skill {
    /** Tiers as a number: T5 = 0 ... T0 = 5, the boss 6. */
    public final float level;
    /** Whole tier for the new routines. T0 shares the boss execution profile, but trains separately. */
    private final int trainingLevel;
    public final int reactionTicks;
    public final float trackRate;
    public final float predict;
    public final float turnGain;
    public final float maxTurn;
    public final float aimError;
    public final float missWindow;
    public final float chargeTarget;
    public final float chargeSpread;
    public final float critChance;
    public final float strafeSkill;
    public final float spacing;
    public final float sprintReset;
    public final float sTap;
    public final float jumpReset;
    public final float timingError;
    public final int switchTicks;
    public final int inventoryTicks;
    public final int itemTicks;
    public final float healBelow;
    public final float totemHealth;
    public final float itemCooldown;
    /**
     * Chance a swing comes one tick late: the first click as it gets back in reach, or the click once its charge is
     * back. Measured: one tick late on every swing loses 2-38 to the same bot on time, so consistency is what
     * separates the best. Tuned on the beast kit: Boss beats T1 (0.33) ~30-10, T1 beats T2 (0.55) 34-6,
     * T2 beats T3 (0.65) 30-10, T3 beats T4 (0.78) 35-5.
     */
    public final float lateChance;
    /**
     * 1.1.4: how far past its reach a bot sometimes thinks it can hit (blocks), and on what share of swings. The swing
     * whiffs and spends the charge, which better players punish (Technique.WHIFF_PUNISH). Measured before: hit rate was
     * 96-100% at every tier, because bots only clicked with the crosshair on; real players whiff all the time.
     */
    /**
     * 1.1.5: how well it has mastered tactics, 0 (T5) to 1 (boss): how often the tactical layer re-decides, how noisy
     * its choices are, how well it reads the opponent's charge and judges spacing. Progressive, not on/off.
     */
    public final float mastery;
    private static final float[] MASTERY = {0f, 0.25f, 0.5f, 0.75f, 0.9f, 1f, 1f};
    /**
     * 1.1.5: meaningful mistakes per 30 seconds of fighting (research notes: T5 6-12, T4 4-8, T3 2-5, T2 1-3, T1
     * 0.4-1.5, T0 under 0.4). During one (a "lapse", 10-25 ticks) it plays sloppily: walks in with an empty swing,
     * stops strafing, swings late, aims worse. Fights get the swings real fights have.
     */
    public final float lapsesPer30s;
    private static final float[] LAPSES = {8f, 5f, 3f, 1.8f, 0.8f, 0.2f, 0f};
    public final float reachMisjudge;
    public final float reachMisjudgeChance;
    private static final float[] MISJUDGE = {0.9f, 0.6f, 0.35f, 0.15f, 0.05f, 0f, 0f};
    private static final float[] MISJUDGE_CHANCE = {0.25f, 0.15f, 0.1f, 0.05f, 0.02f, 0f, 0f};
    /** By tier: T5, T4, T3, T2, T1, T0, boss. */
    /**
     * 1.1.3, measured on dia-v2 (the default kit, 20-minute fights): T2 at 0.55 beat T3 only 12-8 and T1 beat T2 12-8;
     * T2 at T1's 0.33 beat T3 16-3, while slower items, reactions or fewer crits on T3 changed little. So the ladder
     * is spread out here.
     */
    private static final float[] LATE = {0.85f, 0.75f, 0.55f, 0.33f, 0.15f, 0f, 0f};
    /** Test only: plays without the combat-rework techniques, as a baseline for bot-vs-bot comparisons. */
    boolean legacy;
    /** Test only: also knows the techniques still being tried out. */
    boolean experimental;

    private Skill(Tier a, Tier b, float t, float level) {
        this(a, b, t, level, Math.round(level));
    }

    private Skill(Tier a, Tier b, float t, float level, int trainingLevel) {
        this.trainingLevel = trainingLevel;
        this.level = level;
        reactionTicks = Math.round(Mth.lerp(t, a.reactionTicks, b.reactionTicks));
        trackRate = Mth.lerp(t, a.trackRate, b.trackRate);
        predict = Mth.lerp(t, a.predict, b.predict);
        turnGain = Mth.lerp(t, a.turnGain, b.turnGain);
        maxTurn = Mth.lerp(t, a.maxTurn, b.maxTurn);
        aimError = Mth.lerp(t, a.aimError, b.aimError);
        missWindow = Mth.lerp(t, a.missWindow, b.missWindow);
        chargeTarget = Mth.lerp(t, a.chargeTarget, b.chargeTarget);
        chargeSpread = Mth.lerp(t, a.chargeSpread, b.chargeSpread);
        critChance = Mth.lerp(t, a.critChance, b.critChance);
        strafeSkill = Mth.lerp(t, a.strafeSkill, b.strafeSkill);
        spacing = Mth.lerp(t, a.spacing, b.spacing);
        sprintReset = Mth.lerp(t, a.sprintReset, b.sprintReset);
        sTap = Mth.lerp(t, a.sTap, b.sTap);
        jumpReset = Mth.lerp(t, a.jumpReset, b.jumpReset);
        timingError = Mth.lerp(t, a.timingError, b.timingError);
        switchTicks = Math.round(Mth.lerp(t, a.switchTicks, b.switchTicks));
        inventoryTicks = Math.round(Mth.lerp(t, a.inventoryTicks, b.inventoryTicks));
        itemTicks = Math.max(1, Math.round(Mth.lerp(t, a.itemTicks, b.itemTicks)));
        healBelow = Mth.lerp(t, a.healBelow, b.healBelow);
        totemHealth = Mth.lerp(t, a.totemHealth, b.totemHealth);
        itemCooldown = Mth.lerp(t, a.itemCooldown, b.itemCooldown);
        lateChance = Mth.lerp(t, LATE[a.ordinal()], LATE[b.ordinal()]);
        reachMisjudge = Mth.lerp(t, MISJUDGE[a.ordinal()], MISJUDGE[b.ordinal()]);
        mastery = Mth.lerp(t, MASTERY[a.ordinal()], MASTERY[b.ordinal()]);
        lapsesPer30s = Mth.lerp(t, LAPSES[a.ordinal()], LAPSES[b.ordinal()]);
        reachMisjudgeChance = Mth.lerp(t, MISJUDGE_CHANCE[a.ordinal()], MISJUDGE_CHANCE[b.ordinal()]);
    }

    /** A copy of {@code base} bent toward a T0 or Final Boss {@link Stance}. */
    private Skill(Skill base, Stance stance) {
        boolean berserk = stance == Stance.BERSERK;
        boolean fortress = stance == Stance.FORTRESS;
        level = base.level;
        trainingLevel = base.trainingLevel;
        reactionTicks = base.reactionTicks;
        trackRate = base.trackRate;
        predict = base.predict;
        turnGain = base.turnGain;
        maxTurn = base.maxTurn;
        aimError = base.aimError;
        missWindow = base.missWindow;
        chargeTarget = base.chargeTarget;
        chargeSpread = base.chargeSpread;
        critChance = berserk ? 1f : base.critChance;
        strafeSkill = fortress ? 1f : base.strafeSkill;
        // Both fight from the edge of reach (crowding loses trades); a fortress from the very edge.
        spacing = fortress ? Math.max(base.spacing, 2.98f) : base.spacing;
        sprintReset = berserk ? 1f : base.sprintReset;
        sTap = fortress ? 1f : base.sTap;
        jumpReset = base.jumpReset;
        timingError = base.timingError;
        switchTicks = base.switchTicks;
        inventoryTicks = base.inventoryTicks;
        itemTicks = base.itemTicks;
        healBelow = berserk ? base.healBelow - 3f : fortress ? base.healBelow + 3f : base.healBelow;
        totemHealth = fortress ? base.totemHealth + 4f : base.totemHealth;
        itemCooldown = berserk ? base.itemCooldown * 0.6f : fortress ? base.itemCooldown * 1.2f : base.itemCooldown;
        lateChance = base.lateChance;
        reachMisjudge = base.reachMisjudge;
        mastery = base.mastery;
        lapsesPer30s = base.lapsesPer30s;
        reachMisjudgeChance = base.reachMisjudgeChance;
    }

    /** This skill as played in {@code stance}; unchanged when balanced. */
    Skill in(Stance stance) {
        if (stance == Stance.BALANCED) {
            return this;
        }
        Skill styled = new Skill(this, stance);
        styled.legacy = legacy;
        styled.experimental = experimental;
        return styled;
    }

    /** @param form tiers above (positive) or below (negative) the bot's tier it really plays at */
    static Skill of(Tier tier, float form) {
        // Both use the same execution settings. Keep their distinct levels for technique selection.
        if (tier == Tier.BOSS || tier == Tier.T0) {
            return new Skill(Tier.BOSS, Tier.BOSS, 0, Tier.BOSS.ordinal(), tier.ordinal());
        }
        Tier[] tiers = Tier.values();
        float level = Mth.clamp(tier.ordinal() + form, 0, Tier.T0.ordinal());
        int low = Mth.floor(level);
        int high = Math.min(low + 1, Tier.T0.ordinal());
        return new Skill(tiers[low], tiers[high], level - low, level);
    }

    /** TEST ONLY: one tier's numbers at another tier's level. */
    static Skill numbers(Tier numbers, float level) {
        return new Skill(numbers, numbers, 0, level);
    }

    /** Both top tiers retain one-tick execution. */
    public boolean perfect() {
        return level >= Tier.BOSS.ordinal();
    }

    /** Advanced routines unlock for the entire tier, including the low end of its form range. */
    boolean trained(Technique technique) {
        return !legacy && trainingLevel >= technique.from.ordinal();
    }

    /** @return true if this skill knows the technique at all */
    boolean knows(Technique technique) {
        if ((legacy && technique.fresh) || (technique.experimental && !experimental)) {
            return false;
        }
        return level + 0.25f >= technique.from.ordinal();
    }

    /** Scales a base cooldown in ticks by {@link #itemCooldown}. */
    int cooldown(int baseTicks) {
        return Math.round(baseTicks * itemCooldown);
    }
}
