package carpetf.bot;

import carpetf.CarpetF;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.world.damagesource.DamageSource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The running {@link Mode}s, and the hooks BotManager and BotBrain call so each mode's rules apply only to its own
 * players: nobody outside a mode can hurt or be targeted by someone in it, and lethal hits never kill a mode's player
 * unless the mode says so. Other mods (Riftlands PvP) add their modes here.
 */
public final class Modes {
    private static final List<Mode> ACTIVE = new ArrayList<>();
    /**
     * Who is in which mode, kept up to date by modes that {@link #claim} their players, so the lookups bots make every
     * tick don't ask every running mode. Unclaimed players fall back to asking each mode.
     */
    private static final Map<UUID, Mode> CLAIMS = new HashMap<>();

    private Modes() {
    }

    /** The running modes. */
    public static List<Mode> all() {
        return List.copyOf(ACTIVE);
    }

    public static void add(Mode mode) {
        ACTIVE.add(mode);
        clearCache();
    }

    /**
     * 1.1.6: {@link #of} answered once per player per tick. Profiled (150-bot FFA): it was 15% of all server time,
     * called for every bot and player pair many times a tick (targeting, threats, focus fire, the tactical layer).
     * Cleared each tick and whenever anyone joins or leaves a mode.
     */
    private static final Map<UUID, Mode> CACHE = new HashMap<>();
    private static final Mode NONE = new Mode() {
        public String title() { return ""; }
        public boolean tick() { return true; }
        public boolean involves(ServerPlayer player) { return false; }
        public boolean ownsBot(String name) { return false; }
        public boolean allowDamage(ServerPlayer victim, @Nullable ServerPlayer attacker) { return true; }
        public boolean knockout(ServerPlayer victim) { return false; }
        public void hit(ServerPlayer attacker, ServerPlayer victim) { }
        public boolean enemies(FakePlayer bot, ServerPlayer other) { return false; }
        public void leave(ServerPlayer player) { }
        public void end() { }
    };

    /** Records that a player (human or bot) is in this mode, for fast lookups. Call {@link #unclaim} when they leave. */
    public static void claim(ServerPlayer player, Mode mode) {
        CLAIMS.put(player.getUUID(), mode);
        clearCache();
    }

    public static void unclaim(ServerPlayer player, Mode mode) {
        CLAIMS.remove(player.getUUID(), mode);
        clearCache();
    }

    // A user mode may re-enter lookup from its callbacks. Only certify an empty
    // mode domain if the current tick's lookup table has no positive answers.
    private static boolean positiveCached;
    private static int revision = 1;

    public static int revision() {
        return revision;
    }

    private static void clearCache() {
        CACHE.clear();
        positiveCached = false;
        revision++;
    }

    static boolean unmanaged() {
        return !positiveCached && ACTIVE.isEmpty() && CLAIMS.isEmpty();
    }

    public static @Nullable Mode of(ServerPlayer player) {
        if (ACTIVE.isEmpty() && CLAIMS.isEmpty()) return null;
        Mode cached = CACHE.get(player.getUUID());
        if (cached != null) return cached == NONE ? null : cached;
        Mode found = lookup(player);
        CACHE.put(player.getUUID(), found == null ? NONE : found);
        if (found != null) positiveCached = true;
        return found;
    }

    private static @Nullable Mode lookup(ServerPlayer player) {
        Mode claimed = CLAIMS.get(player.getUUID());
        if (claimed != null) {
            if (ACTIVE.contains(claimed) && claimed.involves(player)) return claimed;
            CLAIMS.remove(player.getUUID(), claimed);
        }
        for (Mode mode : ACTIVE) {
            if (mode.involves(player)) return mode;
        }
        return null;
    }

    public static <T extends Mode> @Nullable T find(Class<T> type) {
        for (Mode mode : ACTIVE) {
            if (type.isInstance(mode)) return type.cast(mode);
        }
        return null;
    }

    /** Whether this player is in a mode (so can't start or join anything else). */
    public static boolean busy(ServerPlayer player) {
        return of(player) != null;
    }

    /** The mode this player is in, for the "Leave" button, or null. */
    public static @Nullable String titleOf(ServerPlayer player) {
        Mode mode = of(player);
        return mode == null ? null : mode.title();
    }

    /** True for bots a mode spawned: they're managed by it, not by hand. */
    public static boolean owns(String botName) {
        for (Mode mode : ACTIVE) {
            if (mode.ownsBot(botName)) return true;
        }
        return false;
    }

    /** Leaves whatever mode the player is in. @return false if they weren't in one */
    public static boolean leave(ServerPlayer player) {
        Mode mode = of(player);
        if (mode == null) return false;
        mode.leave(player);
        clearCache();
        return true;
    }

    static void tick() {
        clearCache();
        for (Mode mode : List.copyOf(ACTIVE)) {
            boolean running;
            try {
                running = mode.tick();
            } catch (RuntimeException e) {
                CarpetF.LOGGER.error("{} failed; ending it", mode.title(), e);
                running = false;
            }
            if (!running) endLogged(mode);
        }
    }

    /** Ends a mode now (as if its tick had returned false). */
    public static void end(Mode mode) {
        clearCache();
        if (ACTIVE.remove(mode)) {
            try {
                mode.end();
            } finally {
                CLAIMS.values().removeIf(m -> m == mode);
            }
        }
    }

    /** Server stop: every mode puts everything back before the world saves. */
    static void stopAll() {
        for (Mode mode : List.copyOf(ACTIVE)) {
            endLogged(mode);
        }
        CLAIMS.clear();
        clearCache();
    }

    /** One mode that can't clean up after itself takes neither the server nor the other modes down with it. */
    private static void endLogged(Mode mode) {
        try {
            end(mode);
        } catch (RuntimeException e) {
            CarpetF.LOGGER.error("{} failed to end", mode.title(), e);
        }
    }

    /** @return null if no mode has a say, else whether the damage goes through */
    static @Nullable Boolean allowDamage(ServerPlayer victim, DamageSource source) {
        Mode mode = of(victim);
        ServerPlayer attacker = source.getEntity() instanceof ServerPlayer p && p != victim ? p : null;
        Mode attackers = attacker == null ? null : of(attacker);
        if (mode == null && attackers == null) return null;
        if (mode != attackers && attacker != null) return false;
        return mode.allowDamage(victim, attacker);
    }

    /** @return true if a mode took the lethal hit (the death is cancelled) */
    static boolean allowDeath(ServerPlayer victim) {
        Mode mode = of(victim);
        if (mode == null) return false;
        if (!mode.knockout(victim)) return false;
        if (victim.getHealth() <= 0) victim.setHealth(1);
        return true;
    }

    /** Whether a mode has a say over this player's death (it may still let them die for real). */
    static boolean inMode(ServerPlayer player) {
        return of(player) != null;
    }

    /** @return true if the hit was inside a mode */
    static boolean hit(ServerPlayer attacker, ServerPlayer victim) {
        Mode mode = of(victim);
        if (mode == null) return false;
        if (mode == of(attacker)) mode.hit(attacker, victim);
        return true;
    }

    static void used(ServerPlayer player, Stat<?> stat, int amount) {
        Mode mode = of(player);
        if (mode != null) mode.used(player, stat, amount);
    }

    /** @return null if no mode has a say, else whether the bot should fight this player */
    static @Nullable Boolean isEnemy(FakePlayer bot, ServerPlayer other) {
        Mode mode = of(bot);
        if (mode == null) return of(other) == null ? null : false;
        return mode == of(other) && mode.enemies(bot, other);
    }

    /** Bots in a mode only go after enemies in the same mode; bots outside never go after anyone in one. */
    static boolean mayTarget(FakePlayer bot, ServerPlayer other) {
        Boolean enemy = isEnemy(bot, other);
        return enemy == null || enemy;
    }

    static @Nullable ServerPlayer pickTarget(FakePlayer bot) {
        Mode mode = of(bot);
        return mode == null ? null : mode.pickTarget(bot);
    }

    static boolean steer(FakePlayer bot, BotBrain brain) {
        Mode mode = of(bot);
        return mode != null && mode.steer(bot, brain);
    }

    static @Nullable BotArena arenaOf(FakePlayer bot) {
        Mode mode = of(bot);
        return mode == null ? null : mode.arena(bot);
    }

    static @Nullable SpawnPoint respawnPoint(String botName) {
        for (Mode mode : ACTIVE) {
            if (mode.ownsBot(botName)) return mode.respawnPoint(botName);
        }
        return null;
    }

    static void botDied(FakePlayer bot) {
        Mode mode = of(bot);
        if (mode != null) mode.botDied(bot);
    }
}
