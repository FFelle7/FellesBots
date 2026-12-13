package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * What a bot has seen of its current opponent, and nothing it couldn't have seen (1.1.4). Its health is an estimate
 * built from the hits the bot landed and the healing it watched, not the real number (vanilla shows nobody another
 * player's health). Habits are kept as faded averages: a new observation counts fully, older ones fade by
 * {@link #fade}, which comes from how many events the tier can keep in mind (T5 about one, T3 five, T1 two dozen, the
 * boss four dozen; the MCTiers-style research notes' "pattern memory"). Worse players forget what they saw at once
 * and keep falling for the same thing.
 *
 * <ul>
 *   <li>whiffs: they swung while out of reach, so their weapon is uncharged for a moment (a free hit)</li>
 *   <li>after we hit them: how often they jump (to crit back), raise a shield, or back off</li>
 *   <li>the health they start eating at (their heal threshold), and whether they eat in reach</li>
 * </ul>
 */
final class OpponentModel {
    /** Remembered events per tier: T5, T4, T3, T2, T1, T0, boss. */
    private static final float[] MEMORY = {1, 3, 5, 10, 24, 48, 48};
    private static final int WATCH_TICKS = 10;
    private static final float MAX_ESTIMATE = 24;

    private final FakePlayer bot;
    private @Nullable ServerPlayer target;
    private float fade;
    private float healthEstimate = 20;
    private int lastDamagedAt = -1000;
    private int lastRegenTick;

    // Habits: weighted counts with their weights, so the average is hits / weight.
    private float jumpAfterHit, shieldAfterHit, backAfterHit, afterHitWeight;
    private float healAt, healWeight;
    private float eatsInReach, eatWeight;

    private int hitAt = -1000;
    private boolean watchedJump, watchedShield, watchedBack;
    private double distAtHit;
    private int lastSwingSeen = -1;
    private int whiffAt = -1000;
    private int whiffs, swingsSeen;
    private boolean wasEating;

    OpponentModel(FakePlayer bot) {
        this.bot = bot;
    }

    /** Once a tick with the current target (null: nobody). Forgets everything about the previous opponent. */
    void observe(@Nullable ServerPlayer target, Skill skill) {
        if (target != this.target) {
            this.target = target;
            reset();
        }
        if (target == null) return;
        fade = 1 - 1 / MEMORY[Math.min(MEMORY.length - 1, Math.max(0, Math.round(skill.level)))];
        int now = bot.tickCount;
        double dist = bot.distanceTo(target);
        // Their swing: a whiff if it couldn't reach anyone (us, out of their reach).
        int sinceSwing = ((SwingTracker) target).carpetf$ticksSinceSwing();
        if (sinceSwing == 0 && lastSwingSeen != now) {
            lastSwingSeen = now;
            swingsSeen++;
            if (dist > target.entityInteractionRange() + 0.6) {
                whiffAt = now;
                whiffs++;
            }
        }
        // What they do after our hit.
        if (now - hitAt <= WATCH_TICKS) {
            if (!target.onGround() && target.getDeltaMovement().y > 0.05) watchedJump = true;
            if (target.isBlocking()) watchedShield = true;
            if (dist > distAtHit + 1.2) watchedBack = true;
        } else if (now - hitAt == WATCH_TICKS + 1) {
            afterHitWeight = afterHitWeight * fade + 1;
            jumpAfterHit = jumpAfterHit * fade + (watchedJump ? 1 : 0);
            shieldAfterHit = shieldAfterHit * fade + (watchedShield ? 1 : 0);
            backAfterHit = backAfterHit * fade + (watchedBack ? 1 : 0);
        }
        // Eating: when and where they start, and the apple's health when they finish.
        boolean eating = target.isUsingItem() && !target.isBlocking() && ItemKinds.isGoldenApple(target.getUseItem());
        if (eating && !wasEating) {
            healWeight = healWeight * fade + 1;
            healAt = healAt * fade + healthEstimate;
            eatWeight = eatWeight * fade + 1;
            eatsInReach = eatsInReach * fade + (dist < 3.5 ? 1 : 0);
        }
        if (!eating && wasEating && target.getUseItem().isEmpty()) {
            healthEstimate = Math.min(MAX_ESTIMATE, healthEstimate + 6);
        }
        wasEating = eating;
        // Out of the fight for a while: they had time to heal a bit.
        if (now - lastDamagedAt > 80 && now - lastRegenTick >= 40) {
            lastRegenTick = now;
            healthEstimate = Math.min(20, healthEstimate + 1);
        }
    }

    private void reset() {
        healthEstimate = 20;
        jumpAfterHit = shieldAfterHit = backAfterHit = afterHitWeight = 0;
        healAt = healWeight = eatsInReach = eatWeight = 0;
        hitAt = whiffAt = -1000;
        whiffs = swingsSeen = 0;
        wasEating = false;
    }

    /** The bot hit this player for {@code damage} (it sees the hit land and roughly knows its weapon). */
    void dealt(ServerPlayer victim, float damage) {
        if (victim != target) return;
        healthEstimate = Math.max(1, healthEstimate - damage);
        lastDamagedAt = bot.tickCount;
        hitAt = bot.tickCount;
        distAtHit = bot.distanceTo(victim);
        watchedJump = watchedShield = watchedBack = false;
    }

    /** A healing potion splashed on them (seen). */
    void sawHeal(float amount) {
        healthEstimate = Math.min(MAX_ESTIMATE, healthEstimate + amount);
    }

    /** Their health as far as the bot can tell. */
    float health() {
        return healthEstimate;
    }

    /** Ticks since they whiffed a swing (their weapon is uncharged for about a cooldown afterwards). */
    int ticksSinceWhiff() {
        return bot.tickCount - whiffAt;
    }

    /** Share of their swings that hit nothing (early, out of reach). */
    float whiffRate() {
        return swingsSeen < 3 ? 0 : (float) whiffs / swingsSeen;
    }

    float jumpsAfterHit() {
        return afterHitWeight < 1.5f ? 0 : jumpAfterHit / afterHitWeight;
    }

    float shieldsAfterHit() {
        return afterHitWeight < 1.5f ? 0 : shieldAfterHit / afterHitWeight;
    }

    float backsOffAfterHit() {
        return afterHitWeight < 1.5f ? 0 : backAfterHit / afterHitWeight;
    }

    /** The estimated health they start eating at, or -1 if not seen yet. */
    float healThreshold() {
        return healWeight < 1 ? -1 : healAt / healWeight;
    }

    float eatsInReach() {
        return eatWeight < 1 ? 0 : eatsInReach / eatWeight;
    }

    /** One line for the debug log. */
    String describe() {
        return String.format(Locale.ROOT, "hp~%.0f whiffs %d/%d jump %.0f%% shield %.0f%% back %.0f%% heals at %s eats in reach %.0f%%",
            healthEstimate, whiffs, swingsSeen, jumpsAfterHit() * 100, shieldsAfterHit() * 100, backsOffAfterHit() * 100,
            healThreshold() < 0 ? "?" : String.format(Locale.ROOT, "%.0f", healThreshold()), eatsInReach() * 100);
    }

    static boolean isGapple(ItemStack stack) {
        return ItemKinds.isGoldenApple(stack);
    }
}
