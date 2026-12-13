package carpetf.bot;

import net.minecraft.util.RandomSource;

/**
 * Every bot's hidden form, like real players: a low or high version of its tier, never another tier. Never shown in
 * game; rolled from the bot's name and a per-server-start salt, so a bot keeps its form across deaths until the server
 * restarts.
 */
final class Form {
    private static final float DAY_TO_DAY = 0.2f;
    /** Never more than this far from its tier: a high or low version of it, not another tier. */
    private static final float MAX = 0.45f;

    private Form() {
    }

    /**
     * @return how many tiers above (positive) or below (negative) its tier the bot plays. Since 1.1.3 it stays inside the
     * tier, like MCTiers' low and high halves (LT3 / HT3): the user saw a "washed" T3 (-1.9) and a "boosted" T5 (+1.2)
     * decide duels the tiers said they should lose, so the cracked/boosted/washed rolls are gone.
     */
    static float roll(String name, long salt) {
        // Mixed, so similar names (Bot1, Bot2, ...) don't get similar forms.
        RandomSource random = RandomSource.create(mix(name.hashCode() ^ salt));
        return Math.max(-MAX, Math.min(MAX, (float) random.nextGaussian() * DAY_TO_DAY));
    }

    /** SplitMix64's finalizer: nearby inputs give unrelated outputs. */
    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** For the server log only. */
    static String describe(float form) {
        return form >= 0.25f ? "high" : form <= -0.25f ? "low" : "normal";
    }
}
