package carpetf.bot;

import org.jspecify.annotations.Nullable;

/**
 * Per-bot configuration. Kept separate from the entity so it survives the bot dying and respawning.
 *
 * @param target name of the one player this bot fights (a duel), or null to pick targets by {@link BotMode}
 * @param invincible gives the bot Resistance 255 for infinite time, so it takes no damage
 */
public record BotSettings(Kit kit, Tier tier, BotMode mode, @Nullable String target, boolean respawn, boolean invincible, Personality personality) {

    public static BotSettings defaults() {
        return new BotSettings(KitRegistry.defaultKit(), Tier.T4, BotMode.FIGHT, null, true, false, Personality.roll());
    }

    public BotSettings withPersonality(Personality personality) {
        return new BotSettings(kit, tier, mode, target, respawn, invincible, personality);
    }

    public BotSettings withKit(Kit kit) {
        return new BotSettings(kit, tier, mode, target, respawn, invincible, personality);
    }

    public BotSettings withTier(Tier tier) {
        return new BotSettings(kit, tier, mode, target, respawn, invincible, personality);
    }

    public BotSettings withMode(BotMode mode) {
        return new BotSettings(kit, tier, mode, target, respawn, invincible, personality);
    }

    public BotSettings withTarget(@Nullable String target) {
        return new BotSettings(kit, tier, mode, target, respawn, invincible, personality);
    }

    public BotSettings withRespawn(boolean respawn) {
        return new BotSettings(kit, tier, mode, target, respawn, invincible, personality);
    }

    public BotSettings withInvincible(boolean invincible) {
        return new BotSettings(kit, tier, mode, target, respawn, invincible, personality);
    }
}
