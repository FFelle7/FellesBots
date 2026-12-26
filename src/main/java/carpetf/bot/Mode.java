package carpetf.bot;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import org.jspecify.annotations.Nullable;

/**
 * A game mode that owns some players and bots for a while (duels, team fights, FFA arenas, spawn FFA...). Since 1.1.0
 * the modes themselves live in other mods (Riftlands PvP); F-Bots only asks every running mode, through
 * {@link Modes}, the questions its bots need answered (who may hurt whom, what a lethal hit means, who a bot should
 * fight), so the rules of one mode never leak into another and nobody is in two at once.
 */
public interface Mode {
    /** Shown to players, e.g. on the "Leave" button. */
    String title();

    /** One server tick. @return false once the mode is over (it is then {@link #end ended}). */
    boolean tick();

    /** Whether this player (human or bot) belongs to the mode right now. */
    boolean involves(ServerPlayer player);

    /** Whether the mode spawned and manages the bot with this name. */
    boolean ownsBot(String name);

    /**
     * Damage to someone in this mode. {@code attacker} is null for damage nobody dealt (falls, lava) and is always in
     * this mode otherwise. @return false to cancel it
     */
    boolean allowDamage(ServerPlayer victim, @Nullable ServerPlayer attacker);

    /**
     * Lethal damage to someone in this mode. @return true to cancel the death (the mode decides what it means), false
     * to let the player die for real (an FFA bot that respawns through {@link #respawnPoint})
     */
    boolean knockout(ServerPlayer victim);

    /** A hit that did damage between two players of this mode. */
    void hit(ServerPlayer attacker, ServerPlayer victim);

    /** Whether {@code bot} should fight {@code other} (both in this mode). */
    boolean enemies(FakePlayer bot, ServerPlayer other);

    /** The target this mode wants {@code bot} to pick, or null to let it choose the usual way among its enemies. */
    default @Nullable ServerPlayer pickTarget(FakePlayer bot) {
        return null;
    }

    /** Moves the bot toward an objective instead of its usual tick. @return true if it used the tick */
    default boolean steer(FakePlayer bot, BotBrain brain) {
        return false;
    }

    /** Optional movement for a practice target. The bot still skips combat and runs normal movement safety. */
    default void idleInput(FakePlayer bot) {
    }

    /**
     * The arena this bot fights in, if the mode wants FFA-style behaviour: the bot searches the whole arena for
     * targets, is brought back inside if it leaves, and may seek the arena's maces. Null for everything else.
     */
    default @Nullable BotArena arena(FakePlayer bot) {
        return null;
    }

    /** Where this mode's bot comes back after a real death (bots with respawn on), or null for its spawn point. */
    default @Nullable SpawnPoint respawnPoint(String botName) {
        return null;
    }

    /** One of this mode's bots died for real ({@link #knockout} returned false). */
    default void botDied(FakePlayer bot) {
    }

    /** A statistic a player of this mode just used (potions thrown, totems popped...), for match stats. */
    default void used(ServerPlayer player, Stat<?> stat, int amount) {
    }

    /** A human leaves (menu, /pvp leave, disconnect). */
    void leave(ServerPlayer player);

    /** Puts everything back: positions, game modes and blocks, and removes the mode's bots. */
    void end();
}
