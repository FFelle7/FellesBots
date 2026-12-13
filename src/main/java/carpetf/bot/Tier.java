package carpetf.bot;

import java.util.Locale;
import java.util.Optional;

/**
 * How well a bot fights. T4 plays like an average player and T5 worse; T1 like the best players in the world, T0
 * better than anyone alive, and the Final Boss perfectly. Bots never get more reach, damage or information than a
 * player would have: a tier only changes how well they play (reaction time, aim, click timing, movement) and which
 * {@link Technique techniques} they know at all. Worse tiers know fewer techniques and execute them worse.
 *
 * <p>Rescaled after playtesting: a real T4-T5 player beat the old T2 easily, so every tier now plays about two of
 * the old tiers harder (T4 is roughly the old T2, T3 the old T1, T1 the old T0), and T0 sits between that and the
 * Final Boss.
 *
 * <p>What the numbers mean in a fight:
 * <ul>
 *   <li>reaction: an average player needs about 300 ms to react, the best about 150 ms, the boss one tick</li>
 *   <li>tracking and prediction: worse players aim where you were a moment ago, good players lead your strafes</li>
 *   <li>mouse speed: every head turn (looking down to pot, flicking to place a web) takes time, faster at better
 *       tiers. Nothing snaps instantly</li>
 *   <li>hit timing: worse players spam-click and land weak hits; better players hit at full cooldown</li>
 *   <li>crits, strafing, spacing, W-taps, S-taps and jump resets all get more frequent and better timed</li>
 *   <li>hotbar and inventory: switching items takes a moment, and anything not on the hotbar has to be dragged
 *       there with the inventory open (standing still, not hitting). Worse players are slower at both and refill
 *       at worse moments</li>
 * </ul>
 *
 * @param reactionTicks ticks before reacting to something new (a target in reach, low health, a popped totem)
 * @param trackRate     how much of the gap to the target's real position its idea of it closes per tick
 * @param predict       how much it leads a moving target (0 = aims where it saw it, 1 = where it really is)
 * @param turnGain      fraction of the remaining angle the head turns per tick, like easing a mouse flick
 * @param maxTurn       max degrees the head turns per tick
 * @param aimError      typical crosshair wander in degrees (also spreads thrown items)
 * @param missWindow    degrees off the hitbox at which it still clicks, and whiffs
 * @param chargeTarget  average attack-cooldown charge (0..1) it swings at
 * @param chargeSpread  how much that varies from swing to swing
 * @param critChance    chance to go for a critical hit on a swing
 * @param strafeSkill   share of the time it circle-strafes in close combat
 * @param spacing       distance it tries to keep from the target
 * @param sprintReset   chance to W-tap after a hit, for full knockback on the next one
 * @param sTap          chance to S-tap after a hit, backing out of the target's reach (needs {@link Technique#S_TAP})
 * @param jumpReset     chance to jump the moment it's hit, taking less knockback
 * @param timingError   ticks a timed input (jump reset, pre-jumped crit, shield block) is typically off by
 * @param switchTicks   ticks between selecting a hotbar slot and using the item
 * @param inventoryTicks ticks to open and close the inventory
 * @param itemTicks     ticks to move one item in the open inventory
 * @param healBelow     health at which it heals (golden apple, healing potion)
 * @param totemHealth   health at which it holds a totem instead of a shield in the offhand
 * @param itemCooldown  multiplier on the wait between item tricks (higher = slower)
 */
public enum Tier {
    //    react track predict gain  turn   error miss  charge spread crit  strafe space  sprint stap  jump  timing swtch inv item heal totem cool
    // Measured (1.0.7): swinging at 97% charge beats waiting for 100% (a tick earlier wins the trade, for 3% less
    // damage): the boss at 1.0 lost 17-23 to T3 on the axe kit, at 0.97 it won 33-7. Aim: only T1, T0 and the boss
    // never wander off a hitbox; T3 and T2 sometimes trail a strafer. T5 plays like an untrained player. Retuned: T3 unchanged as the anchor; T2, T1 and T0 each a clear step up (faster
    // reactions, tighter aim and timing, more crits and jump resets, quicker hands), so the gaps show in fights.
    // 1.1.3 (dia-v2, 2v1): T5 heals late and is slow with items (T3 vs 2x T5 went 6-18 -> 14-10 with this kind of
    // change; worse aim or reactions on T5 changed nothing), T4 a smaller step. Their swing consistency is in Skill.LATE.
    T5("Tier 5", 4, 0.62f, 0.55f, 0.62f, 55f, 2.2f, 4.5f, 0.8f, 0.15f, 0.25f, 0.65f, 2.75f, 0.72f, 0f, 0.5f, 1.7f, 5, 18, 9, 4f, 5.5f, 3.2f),
    T4("Tier 4", 3, 0.7f, 0.73f, 0.7f, 65.2f, 1.4f, 3.2f, 0.95f, 0.04f, 0.65f, 0.8f, 2.82f, 0.85f, 0.55f, 0.74f, 1.12f, 2, 7, 4, 8f, 9.5f, 1.4f),
    T3("Tier 3", 3, 0.8f, 0.85f, 0.8f, 78f, 1.8f, 3f, 0.97f, 0.02f, 0.8f, 1f, 2.9f, 0.92f, 0.75f, 0.9f, 0.8f, 1, 4, 2, 10f, 12f, 0.95f),
    T2("Tier 2", 3, 0.9f, 0.94f, 0.88f, 100f, 1.0f, 1.5f, 0.97f, 0.01f, 0.97f, 1f, 2.94f, 1f, 0.86f, 0.97f, 0.45f, 1, 3, 2, 10.4f, 12.4f, 0.78f),
    T1("Tier 1", 2, 0.94f, 0.97f, 0.92f, 125f, 0.6f, 0.8f, 0.97f, 0f, 1f, 1f, 2.95f, 1f, 0.93f, 1f, 0.35f, 1, 2, 1, 11f, 13f, 0.65f),
    // Hotbar switch: a tick even for the boss. Measured (dia-smp, 20-minute fights): instant switching alone turned a
    // 29-11 win over T1 into 12-28 (the boss lost every stance to a disciplined T1 until this changed).
    T0("Tier 0", 1, 1f, 1f, 1f,   180f, 0f,   0f,  0.97f, 0f,   1f,   1f,   2.95f, 1f,   1f,   1f,   0f,   1,  2,  1, 12f, 14f, 0.5f),
    BOSS("Final Boss", 1, 1f, 1f, 1f,   180f, 0f,   0f,  0.97f, 0f,   1f,   1f,   2.95f, 1f,   1f,   1f,   0f,   1,  2,  1, 12f, 14f, 0.5f);

    public final String displayName;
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

    Tier(String displayName, int reactionTicks, float trackRate, float predict, float turnGain, float maxTurn,
         float aimError, float missWindow, float chargeTarget, float chargeSpread, float critChance, float strafeSkill,
         float spacing, float sprintReset, float sTap, float jumpReset, float timingError, int switchTicks,
         int inventoryTicks, int itemTicks, float healBelow, float totemHealth, float itemCooldown) {
        this.displayName = displayName;
        this.reactionTicks = reactionTicks;
        this.trackRate = trackRate;
        this.predict = predict;
        this.turnGain = turnGain;
        this.maxTurn = maxTurn;
        this.aimError = aimError;
        this.missWindow = missWindow;
        this.chargeTarget = chargeTarget;
        this.chargeSpread = chargeSpread;
        this.critChance = critChance;
        this.strafeSkill = strafeSkill;
        this.spacing = spacing;
        this.sprintReset = sprintReset;
        this.sTap = sTap;
        this.jumpReset = jumpReset;
        this.timingError = timingError;
        this.switchTicks = switchTicks;
        this.inventoryTicks = inventoryTicks;
        this.itemTicks = itemTicks;
        this.healBelow = healBelow;
        this.totemHealth = totemHealth;
        this.itemCooldown = itemCooldown;
    }

    /** Short name used in commands: t5 ... t0, boss. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<Tier> byId(String id) {
        for (Tier tier : values()) {
            if (tier.id().equalsIgnoreCase(id)) {
                return Optional.of(tier);
            }
        }
        return Optional.empty();
    }

    /** One line on how this tier plays, for menus. */
    public String description() {
        return switch (this) {
            case T5 -> "Below average. W-taps and crits now and then, uses shields, webs, pearls and potions, but sloppily";
            case T4 -> "An average player. Steady W-taps and crits, S-taps, jump resets, water clutches and web combos";
            case T3 -> "A good player. Fast, accurate and rarely off; stun-slams and Breach-swaps with a mace";
            case T2 -> "Very good. Quicker reactions and tighter aim than T3, almost every hit lands at full charge";
            case T1 -> "One of the best players in the world. Every technique, elytra dives included, almost never off";
            case T0 -> "The Final Boss: plays perfectly, berserk or as a fortress. No hacks";
            case BOSS -> "Plays perfectly, berserk or as a fortress: one-tick reactions, every hit a crit. No hacks";
        };
    }
}
