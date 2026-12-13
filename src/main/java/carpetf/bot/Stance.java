package carpetf.bot;

import java.util.concurrent.ThreadLocalRandom;

/**
 * How a Tier 0 or Final Boss bot plays this time, rolled every time it spawns. Lower tiers are always
 * {@link #BALANCED} and play by their personality instead.
 * <ul>
 *   <li>{@link #BERSERK}: never lets up. Glued to you, no S-taps, no backing off to heal, every item trick on a short
 *       cooldown, and a Final Boss goes up for a smash whether or not it's sure to land</li>
 *   <li>{@link #FORTRESS}: a wall. Fights at the very edge of reach, S-taps every hit, heals and totems early, keeps
 *       the shield up and only goes up for a smash it knows will land</li>
 * </ul>
 */
enum Stance {
    BALANCED,
    BERSERK,
    FORTRESS;

    static Stance roll(Tier tier) {
        if (tier != Tier.T0 && tier != Tier.BOSS) {
            return BALANCED;
        }
        return ThreadLocalRandom.current().nextBoolean() ? BERSERK : FORTRESS;
    }

    /** What the opponent is told at the start of a duel, or null to say nothing. */
    String announce(String who) {
        return switch (this) {
            case BALANCED -> null;
            case BERSERK -> "⚔ " + who + " is BERSERK: it will never back off.";
            case FORTRESS -> "🛡 " + who + " is a FORTRESS: it waits for your mistakes.";
        };
    }
}
