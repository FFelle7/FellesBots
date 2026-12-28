package carpetf.bot;

import net.minecraft.stats.Stat;
import net.minecraft.world.damagesource.DamageSource;
import java.util.Set;
import carpetf.CarpetF;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Tracks every bot on the server (including bots waiting to respawn) and answers the damage, death and hit hooks.
 * Game modes (duels, team fights, FFA arenas...) live in other mods since 1.1.0 and register as {@link Mode}s.
 */
public final class BotManager {
    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final int RESPAWN_DELAY_TICKS = 40;
    private static final int RANDOM_NAME_ATTEMPTS = 20;

    private static volatile @Nullable BotManager instance;

    /** @param player the live entity, or null while waiting to respawn */
    private record Bot(String name, BotSettings settings, SpawnPoint spawn, SpawnPoint initialSpawn, @Nullable FakePlayer player) {
        Bot withPlayer(@Nullable FakePlayer player) {
            return new Bot(name, settings, spawn, initialSpawn, player);
        }

        Bot withSpawn(SpawnPoint spawn) {
            return new Bot(name, settings, spawn, initialSpawn, player);
        }

        Bot withSettings(BotSettings settings) {
            return new Bot(name, settings, spawn, initialSpawn, player);
        }
    }

    private record Task(int dueTick, Runnable action) {
    }

    private final MinecraftServer server;
    private final RandomSource random = RandomSource.create();
    /** New every server start, so bots' hidden forms are reshuffled between sessions. */
    private final long formSalt = random.nextLong();
    private final Map<String, Bot> bots = new LinkedHashMap<>();
    private final List<Task> tasks = new ArrayList<>();

    private BotManager(MinecraftServer server) {
        this.server = server;
    }

    public static BotManager get() {
        BotManager manager = instance;
        if (manager == null) {
            throw new IllegalStateException("F-Bots: no server is running");
        }
        return manager;
    }

    /** The bot manager, or null when no server is running (or it is stopping and the bots are gone). */
    public static @Nullable BotManager current() {
        return instance;
    }

    /** Whether there is any bot, alive or waiting to respawn. */
    public static boolean hasBots() {
        BotManager manager = instance;
        return manager != null && !manager.bots.isEmpty();
    }

    /** Whether the bot manager is up (the server has started and not stopped). */
    public static boolean running() {
        return instance != null;
    }

    public static void start(MinecraftServer server) {
        KitRegistry.load(server);
        PlayerKits.load();
        NormalWorld.load(server);
        PlayerRecovery.load(server);
        BotOptions.load();
        Leaderboard.load();
        instance = new BotManager(server);
    }

    public static void stop() {
        if (instance != null) {
            Modes.stopAll();
            instance.removeAll();
            instance = null;
        }
        PlacedBlocks.clear();
        PlayerGrid.clear();
        NormalWorld.unload();
        Leaderboard.save();
    }

    /** After {@link #stop}, once every player is saved and gone: nothing of this server is kept for the next one. */
    public static void stopped() {
        PlayerRecovery.unload();
        DebugLog.clear();
        carpetf.menu.Menu.clear();
        carpetf.spectate.Ghosts.clear();
    }

    public MinecraftServer server() {
        return server;
    }

    /** In a mode (watching counts) or Rift Royale. */
    public boolean inMatch(ServerPlayer p) {
        return Modes.busy(p) || Royale.joined(p);
    }

    /**
     * Moves the bots that aren't part of any match from one world to another, around {@code center}, and makes them
     * respawn there. Bots waiting to respawn only get the new spawn point. @return how many moved
     */
    int bringBots(ServerLevel from, ServerLevel to, Vec3 center, int firstSpot) {
        int moved = 0;
        for (Bot bot : List.copyOf(bots.values())) {
            FakePlayer player = bot.player();
            ServerLevel in = player != null ? player.level() : bot.spawn().level();
            if (in != from || managed(bot.name()) || (player != null && Royale.joined(player))) {
                continue;
            }
            Vec3 spot = NormalWorld.around(to, center, firstSpot + moved);
            if (player != null) {
                player.stopRiding();
                if (!player.teleportTo(to, spot.x, spot.y, spot.z, Set.of(), player.getYRot(), 0, true)) continue;
                player.setDeltaMovement(Vec3.ZERO);
                player.fallDistance = 0;
            }
            float yaw = player != null ? player.getYRot() : bot.spawn().yaw();
            bots.put(key(bot.name()), bot.withSpawn(new SpawnPoint(to, spot, yaw, 0)));
            moved++;
        }
        return moved;
    }

    /** A bot was teleported by hand: if that was into or out of the normal world, it respawns where it now is. */
    void teleported(FakePlayer player) {
        Bot bot = bots.get(key(player.getGameProfile().name()));
        if (bot == null || bot.player() != player || managed(bot.name()) || Royale.joined(player)) {
            return;
        }
        if (player.level().dimension() == NormalWorld.KEY || bot.spawn().level().dimension() == NormalWorld.KEY) {
            bots.put(key(bot.name()), bot.withSpawn(new SpawnPoint(player.level(), player.position(),
                player.getYRot(), 0)));
        }
    }

    // --- bots ---

    /** @return an error message, or empty if the bot was spawned */
    public Optional<String> spawn(String name, BotSettings settings, SpawnPoint at) {
        if (!VALID_NAME.matcher(name).matches()) {
            return Optional.of("Bot names must be 3-16 letters, digits or _");
        }
        if (bots.containsKey(key(name))) {
            return Optional.of("A bot named " + name + " already exists");
        }
        if (server.getPlayerList().getPlayerByName(name) != null) {
            return Optional.of("A player named " + name + " is online");
        }
        Bot bot = new Bot(name, settings, at, at, null);
        bots.put(key(name), bot);
        try {
            spawnEntity(bot);
        } catch (RuntimeException e) {
            bots.remove(key(name));
            CarpetF.LOGGER.error("Failed to spawn bot {}", name, e);
            return Optional.of("Failed to spawn " + name + ": " + e.getMessage());
        }
        float form = formOf(name);
        if (settings.tier() != Tier.BOSS && !Form.describe(form).equals("normal")) {
            // Only in the server log: in game, players have to find out the hard way.
            CarpetF.LOGGER.info("Bot {} is {} ({} tiers)", name, Form.describe(form), String.format(Locale.ROOT, "%+.1f", form));
        }
        return Optional.empty();
    }

    float formOf(String name) {
        // Bot-vs-bot tests compare tiers, so every test bot plays exactly at its tier.
        if (System.getenv("CARPETF_TEST") != null) return 0f;
        return Form.roll(name, formSalt);
    }

    /** A free random player-like name if {@link BotOptions#randomNames()} is on, else the first free Bot1, Bot2, ... */
    public String nextFreeName() {
        if (BotOptions.randomNames()) {
            for (int i = 0; i < RANDOM_NAME_ATTEMPTS; i++) {
                String name = BotNames.random(random);
                if (isFree(name)) {
                    return name;
                }
            }
        }
        return nextFreeName("Bot");
    }

    /** base, base2, base3, ... or Bot1, Bot2, ... for "Bot". */
    public String nextFreeName(String base) {
        if (!base.equals("Bot") && isFree(base)) {
            return base;
        }
        for (int i = base.equals("Bot") ? 1 : 2; ; i++) {
            String name = base + i;
            if (isFree(name)) {
                return name;
            }
        }
    }

    /** Whether no bot or player has this name right now. */
    public boolean nameFree(String name) {
        return isFree(name);
    }

    private boolean isFree(String name) {
        return !bots.containsKey(key(name)) && server.getPlayerList().getPlayerByName(name) == null;
    }

    public boolean remove(String name) {
        Bot bot = bots.remove(key(name));
        if (bot == null) {
            return false;
        }
        if (bot.player() != null) {
            bot.player().despawn(Component.literal("Removed"));
        }
        return true;
    }

    public int removeAll() {
        List<String> names = new ArrayList<>(bots.keySet());
        names.forEach(this::remove);
        return names.size();
    }

    /** Changes a bot's settings. A changed kit is applied right away. */
    public boolean update(String name, UnaryOperator<BotSettings> change) {
        Bot bot = bots.get(key(name));
        if (bot == null) {
            return false;
        }
        BotSettings updated = change.apply(bot.settings());
        Bot next = bot.withSettings(updated);
        bots.put(key(name), next);
        FakePlayer player = next.player();
        if (player != null) {
            player.setSettings(updated);
            if (!updated.kit().name().equals(bot.settings().kit().name())) {
                updated.kit().apply(player);
            }
        }
        return true;
    }

    public Collection<String> names() {
        return bots.values().stream().map(Bot::name).toList();
    }

    /** Registered bots, including those waiting to respawn. Read on the server thread. */
    public int count() {
        return bots.size();
    }

    /** Like names().contains(name), including the exact spelling, without copying the server's roster. */
    public boolean containsExactName(String name) {
        Bot bot = bots.get(key(name));
        return bot != null && bot.name().equals(name);
    }

    /** Callers retaining a unique spawn point can distinguish their bot from a later reuse of its name. */
    public boolean containsExactName(String name, SpawnPoint initialSpawn) {
        Bot bot = bots.get(key(name));
        return bot != null && bot.name().equals(name) && bot.initialSpawn() == initialSpawn;
    }

    public Optional<BotSettings> settings(String name) {
        return Optional.ofNullable(bots.get(key(name))).map(Bot::settings);
    }

    public boolean isAlive(String name) {
        Bot bot = bots.get(key(name));
        return bot != null && bot.player() != null;
    }

    /** The live bot, or null if there is none or it's waiting to respawn. */
    public @Nullable FakePlayer player(String name) {
        Bot bot = bots.get(key(name));
        return bot != null ? bot.player() : null;
    }

    /** True for bots that belong to a mode (they're managed by it, not by hand). */
    public boolean managed(String name) {
        return Modes.owns(name) || Royale.ownsBot(name);
    }

    /** The combat engine changed: every live bot works out again how it plays. */
    void refreshSkills() {
        for (Bot bot : bots.values()) {
            if (bot.player() != null) bot.player().setSettings(bot.player().settings());
        }
    }

    void onBotDied(FakePlayer player) {
        String name = player.getGameProfile().name();
        Bot bot = bots.get(key(name));
        if (bot == null || bot.player() != player) {
            return;
        }
        Modes.botDied(player);
        if (bot.settings().respawn()) {
            // Detach first so onBotLeft doesn't forget the bot when the corpse is removed.
            bots.put(key(name), bot.withPlayer(null));
            schedule(RESPAWN_DELAY_TICKS, () -> {
                Bot waiting = bots.get(key(name));
                if (waiting != null && waiting.initialSpawn() == bot.initialSpawn() && waiting.player() == null) {
                    spawnEntity(waiting);
                }
            });
        }
        schedule(1, () -> player.despawn(Component.literal("Died")));
    }

    void onBotLeft(FakePlayer player) {
        String k = key(player.getGameProfile().name());
        Bot bot = bots.get(k);
        if (bot != null && bot.player() == player) {
            bots.remove(k);
        }
    }

    /** Can't start or join anything right now: dead, spectating, in a mode or in Rift Royale. */
    public boolean busy(ServerPlayer p) {
        return !p.isAlive() || p.isSpectator() || carpetf.spectate.Ghosts.is(p) || inMatch(p);
    }

    public static boolean allowDamage(ServerPlayer victim, DamageSource source) {
        if (instance == null) return true;
        // FFA teammates (a coalition or squad) never hurt each other, whatever mode they're in.
        if (victim instanceof FakePlayer bot && source.getEntity() instanceof ServerPlayer attacker && bot.alliedWith(attacker)) return false;
        Boolean mode = Modes.allowDamage(victim, source);
        return mode == null || mode;
    }

    /** @return false if a mode cancelled the death */
    public static boolean allowDeath(ServerPlayer victim) {
        return instance == null || !Modes.allowDeath(victim);
    }

    /** Damage a bot dealt: it saw the hit land, so its opponent model takes it into account. */
    public static void damaged(ServerPlayer attacker, ServerPlayer victim, float damage) {
        if (attacker instanceof FakePlayer bot && attacker != victim) bot.brain().model.dealt(victim, damage);
    }

    public static void hit(ServerPlayer attacker, ServerPlayer victim) {
        if (instance == null || attacker == victim) return;
        // Intruder teaming only happens in BotMode.FFA, and damage across modes is already blocked.
        if (victim instanceof FakePlayer bot) {
            bot.interruptedBy(attacker);
            bot.brain().onHit();
        }
        Modes.hit(attacker, victim);
    }

    public static void used(ServerPlayer player, Stat<?> stat, int amount) {
        if (instance == null) return;
        Modes.used(player, stat, amount);
        Royale.used(player, stat, amount);
    }

    /** A player disconnects: they leave whatever mode they were in (before their data is saved). */
    public static void onPlayerLeave(ServerPlayer p) {
        if (instance != null && !(p instanceof FakePlayer)) {
            Modes.leave(p);
        }
    }

    /** The FFA-style arena this bot fights in, or null. */
    @Nullable BotArena arenaFor(FakePlayer player) {
        return Modes.arenaOf(player);
    }

    // --- ticking ---

    public static void tickIfRunning() {
        if (instance != null) {
            instance.tick();
        }
    }

    private void tick() {
        int now = server.getTickCount();
        List<Task> due = new ArrayList<>();
        for (Iterator<Task> it = tasks.iterator(); it.hasNext(); ) {
            Task task = it.next();
            if (task.dueTick() <= now) {
                due.add(task);
                it.remove();
            }
        }
        due.forEach(task -> task.action().run());
        Modes.tick();
    }

    private void spawnEntity(Bot bot) {
        // A mode's respawning bots (endless FFA) come back where the mode says, not where they first spawned.
        SpawnPoint at = bot.player() == null && bots.containsKey(key(bot.name())) ? Modes.respawnPoint(bot.name()) : null;
        FakePlayer player = FakePlayer.spawn(server, bot.name(), bot.settings(), at != null ? at : bot.spawn());
        bot.settings().kit().apply(player);
        bots.put(key(bot.name()), bot.withPlayer(player));
    }

    /** Runs {@code action} on the server thread after {@code delayTicks} ticks. */
    public void schedule(int delayTicks, Runnable action) {
        tasks.add(new Task(server.getTickCount() + delayTicks, action));
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
