package carpetf.bot;

import carpetf.CarpetF;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterial;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPattern;
import net.minecraft.world.item.equipment.trim.TrimPatterns;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.TeamColor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Rift Royale: a Hoplite-style battle royale that's only offered when a Riftlands world mod is installed. It starts
 * straight away with everyone online: it finds the flattest open ground nearby, builds a colosseum there, puts every
 * team (or solo) in a glass box on rings around it with the kit and its own armor trim, and bots fill every empty slot
 * (one tier, or a random mix). The boxes all open at once, the best loot is in the middle, and the border shrinks onto
 * it. Last team standing wins; afterwards everyone gets their own items back and the arena disappears.
 */
public final class Royale {
    /** What fighters start (and respawn) with. */
    public enum Start {
        FULL("Full kit"), WEAKER("Weaker kit");

        public final String label;

        Start(String label) {
            this.label = label;
        }
    }

    /**
     * @param tier      the bots' tier, or null for a random mix
     * @param spread    0 = spawn boxes round the colosseum; otherwise the map's width (a fresh map of that size)
     * @param lives     lives per fighter (3 = two deaths and back in, from the sky, with the starting kit)
     * @param relief    a map on Riftlands terrain (else vanilla terrain)
     * @param guardians unkillable guardians at some points of interest
     */
    public record Settings(Kit kit, @Nullable Tier tier, int teamSize, int teams, int spread, int lives, Start start,
                           boolean relief, boolean guardians, List<Tier> randomTierPool) {
        public Settings {
            randomTierPool = List.copyOf(randomTierPool);
        }

        public Settings(Kit kit, @Nullable Tier tier, int teamSize, int teams, int spread, int lives, Start start,
                        boolean relief, boolean guardians) {
            this(kit, tier, teamSize, teams, spread, lives, start, relief, guardians, List.of());
        }
        /** Glass boxes round the colosseum (no spread). */
        public Settings(Kit kit, @Nullable Tier tier, int teamSize, int teams) {
            this(kit, tier, teamSize, teams, 0);
        }

        public Settings(Kit kit, @Nullable Tier tier, int teamSize, int teams, int spread) {
            this(kit, tier, teamSize, teams, spread, 1, Start.FULL, true, true);
        }
    }

    /** Spread modes: 0 = spawn boxes, otherwise the map's width (1.1.8: 2.5k and 5k, were 5k and 10k). */
    public static final int[] SPREADS = {0, 2500, 5000};
    public static final int DEFAULT_LIVES = 3;

    private enum Phase { PREPARING, SPAWNING, BOXED, FIGHTING, OVER }

    private static final List<String> RIFTLANDS = List.of("riftlands", "riftlands_highlands", "riftlands_relief");
    /** Up to 250 boxes for solos, and up to 500 fighters in teams. */
    public static final int MAX_SOLOS = 250;
    public static final int MAX_FIGHTERS = 500;
    private static final int BOX_TICKS = 10 * 20;
    private static final int OVER_TICKS = 10 * 20;
    private static final int BOTS_PER_TICK = 8;
    /** Returning legends named in the chat; the rest are counted. */
    private static final int LEGENDS_NAMED = 8;
    private static final int SHRINK_TICKS = 8 * 60 * 20;
    /** 1.1.8 playtest: three times the old 40, so the last fight has room (the colosseum is 115 across). */
    private static final double FINAL_ZONE = 120;
    /** Outside the zone: 3 hearts a second while it's moving, 5 once it has stopped. */
    /** 4 hearts a second outside the zone, moving or not; armor and Protection don't reduce it (damage type tags). */
    private static final float ZONE_DAMAGE_MOVING = 8;
    private static final float ZONE_DAMAGE_STILL = 8;
    /** Drops vanish after 15 seconds, ender pearls after a minute (vanilla items last 5 minutes). */
    private static final int ITEM_LIFE = 15 * 20;
    private static final int PEARL_LIFE = 60 * 20;
    /** Map mode: loot dropped on a death lasts a minute, so someone can come and take it. */
    private static final int DROP_LIFE = 60 * 20;
    private static final int VANILLA_ITEM_LIFE = 6000;
    private static final String TEAM_PREFIX = "royale_";
    /** Bots keep hunting across the arena instead of standing still when everyone is far away. */
    static final double SEARCH_RANGE = 96.0;
    /** Other bots are noticed from a little further away than players. */
    static final double BOT_SEARCH_RANGE = 128.0;

    private record Colour(String name, TeamColor team, Block glass, ChatFormatting chat, ResourceKey<TrimMaterial> trim) {
    }

    private static final List<Colour> COLOURS = List.of(
        new Colour("Red", TeamColor.RED, Blocks.STAINED_GLASS.red(), ChatFormatting.RED, TrimMaterials.REDSTONE),
        new Colour("Blue", TeamColor.BLUE, Blocks.STAINED_GLASS.blue(), ChatFormatting.BLUE, TrimMaterials.LAPIS),
        new Colour("Green", TeamColor.GREEN, Blocks.STAINED_GLASS.lime(), ChatFormatting.GREEN, TrimMaterials.EMERALD),
        new Colour("Yellow", TeamColor.YELLOW, Blocks.STAINED_GLASS.yellow(), ChatFormatting.YELLOW, TrimMaterials.GOLD),
        new Colour("Aqua", TeamColor.AQUA, Blocks.STAINED_GLASS.lightBlue(), ChatFormatting.AQUA, TrimMaterials.DIAMOND),
        new Colour("Pink", TeamColor.LIGHT_PURPLE, Blocks.STAINED_GLASS.magenta(), ChatFormatting.LIGHT_PURPLE, TrimMaterials.AMETHYST),
        new Colour("Orange", TeamColor.GOLD, Blocks.STAINED_GLASS.orange(), ChatFormatting.GOLD, TrimMaterials.COPPER),
        new Colour("White", TeamColor.WHITE, Blocks.STAINED_GLASS.white(), ChatFormatting.WHITE, TrimMaterials.QUARTZ),
        new Colour("Crimson", TeamColor.DARK_RED, Blocks.STAINED_GLASS.brown(), ChatFormatting.DARK_RED, TrimMaterials.RESIN),
        new Colour("Forest", TeamColor.DARK_GREEN, Blocks.STAINED_GLASS.green(), ChatFormatting.DARK_GREEN, TrimMaterials.EMERALD),
        new Colour("Teal", TeamColor.DARK_AQUA, Blocks.STAINED_GLASS.cyan(), ChatFormatting.DARK_AQUA, TrimMaterials.DIAMOND),
        new Colour("Purple", TeamColor.DARK_PURPLE, Blocks.STAINED_GLASS.purple(), ChatFormatting.DARK_PURPLE, TrimMaterials.AMETHYST),
        new Colour("Silver", TeamColor.GRAY, Blocks.STAINED_GLASS.lightGray(), ChatFormatting.GRAY, TrimMaterials.IRON),
        new Colour("Iron", TeamColor.DARK_GRAY, Blocks.STAINED_GLASS.gray(), ChatFormatting.DARK_GRAY, TrimMaterials.IRON),
        new Colour("Navy", TeamColor.DARK_BLUE, Blocks.STAINED_GLASS.blue(), ChatFormatting.DARK_BLUE, TrimMaterials.LAPIS),
        new Colour("Shadow", TeamColor.BLACK, Blocks.STAINED_GLASS.black(), ChatFormatting.BLACK, TrimMaterials.NETHERITE));

    /** Combined with the colour's trim material, so every team's armor looks different. */
    private static final List<ResourceKey<TrimPattern>> PATTERNS = List.of(TrimPatterns.SENTRY, TrimPatterns.DUNE,
        TrimPatterns.COAST, TrimPatterns.WILD, TrimPatterns.WARD, TrimPatterns.EYE, TrimPatterns.VEX, TrimPatterns.TIDE,
        TrimPatterns.SNOUT, TrimPatterns.RIB, TrimPatterns.SPIRE, TrimPatterns.WAYFINDER, TrimPatterns.SHAPER,
        TrimPatterns.SILENCE, TrimPatterns.RAISER, TrimPatterns.HOST, TrimPatterns.FLOW, TrimPatterns.BOLT);

    private static @Nullable Royale current;

    /** A bot waiting to spawn; a returning legend brings its own tier and personality. */
    private record Pending(String name, int team, SpawnPoint at, BotRoster.@Nullable Legend legend) {
    }

    private final MinecraftServer server;
    private final ServerLevel level;
    private final Settings settings;
    private final RandomSource random = RandomSource.create();
    private final List<UUID> joined = new ArrayList<>();
    private final Map<UUID, Kit> ownItems = new HashMap<>();
    private final Map<UUID, SpawnPoint> homes = new HashMap<>();
    private final Map<UUID, GameType> modes = new HashMap<>();
    private final Set<UUID> eliminated = new HashSet<>();
    /** Each fighter's team, by name (players and bots). */
    private final Map<String, Integer> teamOf = new LinkedHashMap<>();
    /** The names in each team, in {@link #teamOf}'s order; built when asked for after a change (null). */
    private @Nullable Map<Integer, List<String>> members;
    private final Set<String> bots = new HashSet<>();
    private final Deque<Pending> toSpawn = new ArrayDeque<>();
    private final Map<Integer, PlayerTeam> scoreTeams = new HashMap<>();
    private final RoyaleArena arena;
    private carpetf.zone.@Nullable Zone zone;
    /** Undoes what the fight did to the arena (blocks placed, mined, blown up) before the arena itself goes. */
    private @Nullable BlockJournal journal;
    private Phase phase = Phase.SPAWNING;
    private int ticks;
    /** End-of-match stats, like the FFA's: combos, totems and heals, plus kills, damage and where each team placed. */
    private final CombatStats stats;
    private final Map<String, Integer> kills = new HashMap<>();
    private final Map<String, Float> damage = new HashMap<>();
    /** Each knocked-out team's final place (1 = winner). */
    private final Map<Integer, Integer> teamPlace = new HashMap<>();
    private int fightTicks;
    private boolean resultsShown;
    /** Map mode (1.1.8): the scattered chests, points of interest and guardians. Null for the box mode. */
    private @Nullable RoyaleMap map;
    /** What everyone starts and respawns with (the kit, or a weaker version of it). */
    private final Kit startKit;
    /** Lives left per fighter name. */
    private final Map<String, Integer> lives = new HashMap<>();
    /** Fighters floating down after a respawn, with slow falling until they land. */
    private final Set<String> falling = new HashSet<>();
    /** Bots that are out (dead for good), by name, with their team: a revive beacon brings them back. */
    private final Map<String, Integer> outBots = new LinkedHashMap<>();
    private final Map<String, BotSettings> botSettings = new HashMap<>();
    /** Members per team (it changes when bots team up). */
    private final Map<Integer, Integer> teamSizes = new HashMap<>();
    /** Pairs of bots that met already (and decided whether to team up). */
    private final Set<Long> met = new HashSet<>();
    /** Where each bot is heading to loot, refreshed every second rather than every tick. */
    private final Map<String, BlockPos> lootTarget = new HashMap<>();
    private final Map<String, Integer> nextLootLook = new HashMap<>();
    /** Map mode while preparing: the players who go in, the spawn spots and the chunks being loaded. */
    private List<ServerPlayer> waiting = List.of();
    private final List<BlockPos> plannedSpots = new ArrayList<>();
    private final List<java.util.concurrent.CompletableFuture<?>> loading = new ArrayList<>();
    private final List<net.minecraft.world.level.ChunkPos> tickets = new ArrayList<>();
    private int nextTicket;
    /** Map mode on a map that isn't generated yet: all of it is generated while preparing (tiles let go when done). */
    private boolean pregenerate;
    private final List<net.minecraft.world.level.ChunkPos> pregenTiles = new ArrayList<>();
    private final List<java.util.Map.Entry<net.minecraft.world.level.ChunkPos, java.util.concurrent.CompletableFuture<?>>> pregenLoading = new ArrayList<>();
    private int nextPregen;
    private int countdownAt = -1;

    private Royale(ServerLevel level, RoyaleArena arena, Settings settings) {
        this.server = level.getServer();
        this.level = level;
        this.arena = arena;
        this.settings = settings;
        this.stats = new CombatStats(settings.kit());
        this.startKit = settings.start() == Start.WEAKER ? weaker(settings.kit()) : settings.kit();
    }

    // --- starting ---

    /** Rift Royale only exists when a Riftlands world mod is on the server too. */
    public static boolean available() {
        return RIFTLANDS.stream().anyMatch(FabricLoader.getInstance()::isModLoaded);
    }

    /** Where a Royale is held when someone starts one (the PvP mod keeps it away from spawn); null: near the host. */
    private static java.util.function.Function<ServerPlayer, @Nullable SpawnPoint> venue = p -> null;
    /** Who is pulled into a Royale when it starts (the PvP mod: players at spawn, not in a match). */
    private static java.util.function.Predicate<ServerPlayer> eligible = p -> true;

    public static void setVenue(java.util.function.Function<ServerPlayer, @Nullable SpawnPoint> where) {
        venue = where == null ? p -> null : where;
    }

    public static void setEligibility(java.util.function.Predicate<ServerPlayer> who) {
        eligible = who == null ? p -> true : who;
    }

    /** Fresh maps for map mode (the PvP mod's royale worlds). */
    private static @Nullable RoyaleWorlds worlds;

    public static void setWorlds(@Nullable RoyaleWorlds provider) {
        worlds = provider;
    }

    /** The ground height at exactly this x, z, from the generator (nothing is generated). */
    public static BlockPos siteAt(ServerLevel level, BlockPos at) {
        var source = level.getChunkSource();
        int y = source.getGenerator().getBaseHeight(at.getX(), at.getZ(),
            net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, source.randomState());
        return new BlockPos(at.getX(), Math.max(y, level.getSeaLevel() + 1), at.getZ());
    }

    /** Where a map's centre goes near a guess: the flattest ground within 384 blocks (for maps made in advance too). */
    public static BlockPos flatSite(ServerLevel level, BlockPos guess) {
        return RoyaleArena.findFlatSite(level, guess, 384);
    }

    private static ServerLevel level(ServerPlayer p) {
        return p.level();
    }

    private static net.minecraft.server.level.@Nullable TicketType ticket;

    /** Called from the mod initializer, while registries are still open. */
    public static void registerTicket() {
        ticket = net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.TICKET_TYPE, "carpetf:royale",
            new net.minecraft.server.level.TicketType(net.minecraft.server.level.TicketType.NO_TIMEOUT,
                net.minecraft.server.level.TicketType.FLAG_LOADING | net.minecraft.server.level.TicketType.FLAG_KEEP_DIMENSION_ACTIVE));
    }

    /** A chunk loaded somewhere: map mode places the chests and points of interest that belong in it. */
    public static void chunkLoaded(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk) {
        if (current != null && current.map != null && current.level == level) current.map.chunkLoaded(chunk);
    }

    /** Whether this bot is one of the running Royale's. */
    static boolean ownsBot(String name) {
        return current != null && (current.bots.stream().anyMatch(name::equalsIgnoreCase)
            || current.map != null && current.map.isGuardian(name));
    }

    /** Whether this player or bot is part of the running match, knocked out or not. */
    public static boolean joined(ServerPlayer player) {
        return current != null && (player instanceof FakePlayer ? current.bots.contains(Duel.name(player))
            : current.joined.contains(player.getUUID()));
    }

    public static boolean running() {
        return current != null;
    }

    /** The largest number of boxes for a team size. */
    public static int maxTeams(int teamSize) {
        return teamSize <= 1 ? MAX_SOLOS : MAX_FIGHTERS / teamSize;
    }

    /** With a random spread there are no boxes to build, so solos can go up to the fighter cap too. */
    public static int maxTeams(int teamSize, int spread) {
        return spread > 0 ? MAX_FIGHTERS / Math.max(1, teamSize) : maxTeams(teamSize);
    }

    /**
     * Starts right away with every player online (who isn't in a duel or spectating): finds flat ground near the
     * host, builds the arena, and fills the rest with bots. @return an error, or empty
     */
    public static Optional<String> start(ServerPlayer host, Settings settings) {
        if (!available()) {
            return Optional.of("Rift Royale needs a Riftlands world mod on the server.");
        }
        if (current != null) {
            return Optional.of("A Rift Royale is already running.");
        }
        BotManager manager = BotManager.get();
        int teams = Math.min(settings.teams(), maxTeams(settings.teamSize(), settings.spread()));
        Settings fixed = new Settings(settings.kit(), settings.tier(), settings.teamSize(), teams, settings.spread(),
            Math.clamp(settings.lives(), 1, 99), settings.start(), settings.relief(), settings.guardians(), settings.randomTierPool());
        ServerLevel mapLevel = settings.spread() > 0 && worlds != null ? worlds.level(settings.relief()) : null;
        if (mapLevel == null && settings.spread() > 0 && worlds != null) mapLevel = worlds.level(!settings.relief());
        if (mapLevel != null) {
            // Map mode: a fresh area of its own world, ringed by a mountain at the border, loaded before anyone goes in.
            host.sendSystemMessage(Component.literal("Making a fresh " + settings.spread() + "-block map...").withStyle(ChatFormatting.GRAY));
            // A map generated in advance (the PvP mod keeps one ready) starts on finished terrain; otherwise the whole
            // map is generated while everyone waits, so nobody plays on terrain that is still being made (1.1.8 fix).
            BlockPos ready = worlds.readyCentre(mapLevel, settings.spread());
            BlockPos guess = ready != null ? ready : worlds.freshCentre(mapLevel, settings.spread());
            BlockPos site = ready != null ? ready : worlds.exactCentre() ? siteAt(mapLevel, guess) : flatSite(mapLevel, guess);
            if (ready == null) worlds.prepare(mapLevel, site, settings.spread());
            RoyaleArena arena = new RoyaleArena(mapLevel, site);
            arena.disposable();
            current = new Royale(mapLevel, arena, fixed);
            current.pregenerate = ready == null;
            current.prepare(level(host).getServer().getPlayerList().getPlayers().stream()
                .filter(p -> !(p instanceof FakePlayer) && p.isAlive() && !p.isSpectator() && !manager.inMatch(p) && eligible.test(p)).toList());
            return Optional.empty();
        }
        SpawnPoint where = venue.apply(host);
        ServerLevel level = where != null ? where.level() : host.level();
        host.sendSystemMessage(Component.literal("Finding flat ground for the arena...").withStyle(ChatFormatting.GRAY));
        BlockPos site = RoyaleArena.findFlatSite(level, where != null ? BlockPos.containing(where.pos()) : host.blockPosition());
        RoyaleArena arena = new RoyaleArena(level, site);
        current = new Royale(level, arena, fixed);
        try {
            current.setUp(level.getServer().getPlayerList().getPlayers().stream()
                .filter(p -> !(p instanceof FakePlayer) && p.isAlive() && !p.isSpectator() && !manager.inMatch(p) && eligible.test(p)).toList());
        } catch (RuntimeException e) {
            CarpetF.LOGGER.error("Rift Royale failed to start", e);
            end();
            return Optional.of("Rift Royale could not start (see the server log).");
        }
        return Optional.empty();
    }

    /** Everyone online is already in; there is nothing to join. */
    public static Optional<String> joinCurrent(ServerPlayer player) {
        return Optional.of(current == null ? "No Rift Royale is running." : "Rift Royale starts with everyone online; this one has begun.");
    }

    public static Optional<String> leaveCurrent(ServerPlayer player) {
        if (current == null || !current.joined.contains(player.getUUID())) {
            return Optional.of("You're not in a Rift Royale.");
        }
        current.leave(player, true);
        return Optional.empty();
    }

    /** Ends it early (operators, server stop). */
    public static void stop() {
        if (current != null) {
            if (current.phase == Phase.FIGHTING) {
                current.fightTicks = current.ticks;
                current.broadcast(Component.literal("The Rift Royale was stopped.").withStyle(ChatFormatting.GOLD));
                attempt("results", current::results);
            }
            end();
        }
    }

    /** Whatever happens while it cleans up, the match is over and the next one can start. */
    private static void end() {
        Royale match = current;
        if (match == null) return;
        try {
            match.cleanup();
        } finally {
            current = null;
        }
    }

    /** One step of the clean-up: if it fails, the others still have to happen (everyone's own items above all). */
    private static void attempt(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            CarpetF.LOGGER.error("Rift Royale clean-up: {} failed", what, e);
        }
    }

    // --- the hooks the rest of the mod calls ---

    public static void tickIfRunning() {
        Royale match = current;
        if (match == null) return;
        boolean running;
        try {
            running = match.tick();
        } catch (RuntimeException e) {
            // Without this the server would go down with everyone still carrying the match's kit.
            CarpetF.LOGGER.error("Rift Royale failed; ending it", e);
            attempt("message", () -> match.broadcast(Component.literal("The Rift Royale hit an error and was stopped.")
                .withStyle(ChatFormatting.RED)));
            running = false;
        }
        if (!running) end();
    }

    /** A player in the match took a lethal hit: they're out, spectating, and nothing drops. @return false to cancel */
    public static boolean allowDeath(ServerPlayer player) {
        if (current != null && player instanceof FakePlayer bot && current.isGuardian(bot)) {
            // Guardians can't be killed.
            bot.setHealth(bot.getMaxHealth());
            return false;
        }
        if (current != null && current.phase != Phase.FIGHTING && !(player instanceof FakePlayer)
            && current.joined.contains(player.getUUID())) {
            // In a box before the start, or after the win: a death here would only cost them their own things.
            player.setHealth(player.getMaxHealth());
            player.clearFire();
            return false;
        }
        if (current != null && current.phase == Phase.FIGHTING && current.inMatch(player)) {
            String name = Duel.name(player);
            if (current.lives.getOrDefault(name, 1) > 1 && !current.borderClosed()) {
                current.loseLife(player);
                return false;
            }
            current.knockedOut(player);
            if (player instanceof FakePlayer && current.teamOf.containsKey(name)) {
                current.outBots.put(name, current.teamOf.get(name));
            }
        }
        if (current == null || player instanceof FakePlayer || !current.fighting(player)) {
            return true;
        }
        current.eliminate(player);
        return false;
    }

    /** A fighter hurt another one: counts toward combos and damage dealt. */
    public static void hit(ServerPlayer attacker, ServerPlayer victim, float amount) {
        if (current == null || current.phase != Phase.FIGHTING || attacker == victim
            || !current.inMatch(attacker) || !current.inMatch(victim)) {
            return;
        }
        String name = Duel.name(attacker);
        if (Objects.equals(current.teamOf.get(name), current.teamOf.get(Duel.name(victim)))) {
            return;
        }
        current.stats.hit(attacker, victim);
        current.damage.merge(name, amount, Float::sum);
    }

    /** Totems popped and healing items used. */
    public static void used(ServerPlayer player, net.minecraft.stats.Stat<?> stat, int amount) {
        if (current != null && current.phase == Phase.FIGHTING && current.inMatch(player)) {
            current.stats.used(player, stat, amount);
        }
    }

    public static void onPlayerLeave(ServerPlayer player) {
        if (current != null && current.joined.contains(player.getUUID())) {
            current.leave(player, false);
        }
    }

    /** Whether a bot may go after this player: Royale fighters only fight each other, never teammates. */
    static boolean mayTarget(FakePlayer bot, ServerPlayer p) {
        if (current == null) {
            return true;
        }
        if (current.map != null) {
            if (current.map.isGuardian(Duel.name(p))) return false;
            if (current.map.isGuardian(Duel.name(bot))) {
                return current.phase == Phase.FIGHTING && current.inMatch(p) && current.map.guardianMayTarget(Duel.name(bot), p);
            }
        }
        boolean botIn = current.bots.contains(Duel.name(bot));
        boolean pIn = current.inMatch(p);
        if (botIn != pIn) {
            return false;
        }
        return !botIn || !Objects.equals(current.teamOf.get(Duel.name(bot)), current.teamOf.get(Duel.name(p)));
    }

    /** Package access for bot target selection: a Royale arena is bigger than the usual 32-block search. */
    static boolean isInRoyale(FakePlayer bot) {
        return current != null && (current.bots.contains(Duel.name(bot)) || current.isGuardian(bot));
    }

    private boolean isGuardian(FakePlayer bot) {
        return map != null && map.isGuardian(Duel.name(bot));
    }

    static double searchRange(ServerPlayer p) {
        return p instanceof FakePlayer ? BOT_SEARCH_RANGE : SEARCH_RANGE;
    }

    /** Everyone currently engaging one of this bot's teammates, however far away they are. */
    static Set<ServerPlayer> teamThreats(FakePlayer bot) {
        Set<ServerPlayer> threats = new HashSet<>();
        if (current == null || !current.hasMates(Duel.name(bot))) return threats;
        Integer team = current.teamOf.get(Duel.name(bot));
        if (team == null) return threats;
        for (String name : current.members(team)) {
            if (name.equals(Duel.name(bot)) || !current.alive(name)) continue;
            ServerPlayer mate = current.bots.contains(name) ? BotManager.get().player(name)
                : current.server.getPlayerList().getPlayerByName(name);
            if (mate != null) {
                ServerPlayer enemy = enemyOf(mate);
                if (enemy != null) threats.add(enemy);
            }
        }
        return threats;
    }

    /** Who a fighter is fighting right now, if anyone. Shared by team assist and threat awareness. */
    private static @Nullable ServerPlayer enemyOf(ServerPlayer fighter) {
        return fighter.getLastHurtByMob() instanceof ServerPlayer hitter && fighter.tickCount - fighter.getLastHurtByMobTimestamp() < 100 ? hitter
            : fighter.getLastHurtMob() instanceof ServerPlayer hit && fighter.tickCount - fighter.getLastHurtMobTimestamp() < 100 ? hit
            : fighter instanceof FakePlayer other ? other.currentTarget() : null;
    }

    /** How far from the middle (along x or z) a bot still feels safe from the closing border. */
    private double safeHalf() {
        double radius = zone.borderHalf();
        double progress = Math.min(1, (double) ticks / (SHRINK_TICKS + settings.teams() * 20));
        double margin = Math.min(radius * 0.35, 12 + 16 * progress);
        return Math.min(radius - margin, radius * (1 - 0.48 * progress));
    }

    /** Where a bot with nothing to do may wander in this match (drifting inward), or null outside one. */
    static Roam.@Nullable Area roamArea(FakePlayer bot) {
        if (current != null && current.isGuardian(bot)) return current.map.guardArea(Duel.name(bot));
        if (current == null || current.zone == null || current.phase != Phase.FIGHTING || !current.bots.contains(Duel.name(bot))) return null;
        Vec3 middle = Vec3.atBottomCenterOf(current.arena.centre);
        // The further out, the more legs lead inward: in a wide match that is where the others end up.
        double out = bot.position().subtract(middle).horizontalDistance();
        return new Roam.Area(middle.x, middle.z, current.safeHalf() - 14, Math.clamp(out / 600, 0.15, 0.8));
    }

    /** An idle bot with no loot left heads for the nearest opponent instead of standing still. */
    private @Nullable ServerPlayer nearestEnemy(FakePlayer bot) {
        ServerPlayer best = null;
        double nearest = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) {
            if (!mayTarget(bot, p) || !p.isAlive() || p.isRemoved() || p.isCreative() || p.isSpectator()) continue;
            double d = bot.distanceToSqr(p);
            if (d < nearest && d <= searchRange(p) * searchRange(p)) {
                nearest = d;
                best = p;
            }
        }
        return best;
    }

    /**
     * A Royale bot with nobody to fight heads for the loot in the middle and opens the chests on the way.
     *
     * @return true if it used the tick
     */
    static boolean guide(FakePlayer bot, BotBrain brain) {
        if (current != null && current.isGuardian(bot)) {
            return current.map.leash(bot, brain);
        }
        if (current == null || current.phase != Phase.FIGHTING || !current.bots.contains(Duel.name(bot))) {
            return false;
        }
        current.useBeaconIfUseful(bot);
        if (current.withTeam(bot, brain)) {
            return true;
        }
        if (brain.target() != null) return false;
        RoyaleArena arena = current.arena;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        double bestPull = Double.MAX_VALUE;
        if (current.map != null) {
            // Map mode: the nearest chest within 64 blocks, looked up once a second.
            String name = Duel.name(bot);
            if (current.ticks >= current.nextLootLook.getOrDefault(name, 0)) {
                current.nextLootLook.put(name, current.ticks + 20);
                BlockPos found = current.map.nearestChest(bot.position(), 64, current.lootedBy(name)::contains);
                if (found != null) current.lootTarget.put(name, found);
                else current.lootTarget.remove(name);
            }
            BlockPos target = current.lootTarget.get(name);
            if (target != null && !current.lootedBy(name).contains(target)
                && current.level.getBlockEntity(target) instanceof ChestBlockEntity chest && !chest.isEmpty()) {
                best = target;
                bestDist = bot.position().distanceToSqr(Vec3.atCenterOf(target));
                bestPull = bestDist;
            }
        }
        for (List<BlockPos> chests : List.of(arena.centreChests, arena.outerChests)) {
            for (BlockPos pos : chests) {
                if (current.lootedBy(Duel.name(bot)).contains(pos)) continue;
                if (current.level.getBlockEntity(pos) instanceof ChestBlockEntity chest && !chest.isEmpty()) {
                    double dist = bot.position().distanceToSqr(Vec3.atCenterOf(pos));
                    double pull = chests == arena.centreChests ? dist * 0.25 : dist;
                    if (pull < bestPull) {
                        bestPull = pull;
                        bestDist = dist;
                        best = pos;
                    }
                }
            }
        }
        if (best != null) {
            if (bestDist <= 2.5 * 2.5 && current.level.getBlockEntity(best) instanceof ChestBlockEntity chest) {
                brain.aim.lookAt(Vec3.atCenterOf(best), bot.skill());
                if (brain.ready("loot")) {
                    brain.cooldown("loot", bot.skill().inventoryTicks + bot.skill().itemTicks * 2);
                    current.loot(bot, chest);
                }
                return true;
            }
            brain.roam.travel(Vec3.atCenterOf(best));
            return true;
        }
        // Loot runs out. When it does, go find a fight rather than hovering near the middle doing nothing.
        // Re-pick only every half second: with hundreds of bots a per-tick full-player scan would be wasteful.
        if (brain.target() == null) {
            String name = Duel.name(bot);
            if (current.ticks >= current.nextHunt.getOrDefault(name, 0)) {
                current.nextHunt.put(name, current.ticks + 10);
                current.huntTarget.put(name, current.nearestEnemy(bot));
            }
            ServerPlayer enemy = current.huntTarget.get(name);
            if (enemy != null && enemy.isAlive() && mayTarget(bot, enemy) && enemy.distanceToSqr(bot) > 16) {
                brain.roam.travel(enemy.position());
                return true;
            }
        }
        // Nobody near and nothing to loot: wander the safe area (BotBrain does that), unless it has closed in on the middle.
        Vec3 middle = Vec3.atBottomCenterOf(arena.centre);
        if (current.safeHalf() < 30 && bot.position().distanceTo(middle) > 8) {
            brain.roam.travel(middle);
            return true;
        }
        return false;
    }

    private final Set<String> retreating = new HashSet<>();

    static boolean retreatInward(FakePlayer bot, BotBrain brain) {
        if (current != null && current.isGuardian(bot)) return false;
        if (current == null || current.phase != Phase.FIGHTING || !current.bots.contains(Duel.name(bot))) return false;
        Vec3 center = Vec3.atBottomCenterOf(current.arena.centre);
        double radius = current.zone.borderHalf();
        double distance = Math.max(Math.abs(bot.getX() - center.x), Math.abs(bot.getZ() - center.z));
        double limit = current.safeHalf();
        String name = Duel.name(bot);
        if (current.retreating.contains(name)) limit -= Math.min(7, radius * 0.15);
        if (distance > limit) {
            current.retreating.add(name);
            brain.cancelAction();
            brain.roam.travel(center, distance > radius - 8);
            return true;
        }
        current.retreating.remove(name);
        return false;
    }

    // --- the match ---

    private boolean tick() {
        ticks++;
        if (phase == Phase.PREPARING) {
            return prepareTick();
        }
        updateTeamGlow();
        if (map != null && phase != Phase.OVER) {
            map.tick(ticks);
            if (phase == Phase.FIGHTING) {
                map.tickGuardians(ticks, fightersAlive(), guardianKit());
                if (ticks % 40 == 0 && settings.teamSize() == 1) teamUp();
            }
        }
        if (!falling.isEmpty()) land();
        if ((phase == Phase.BOXED || phase == Phase.FIGHTING) && ticks % 5 == 0) {
            for (UUID id : joined) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player != null && !eliminated.contains(id)) trim(player, teamOf.get(Duel.name(player)));
            }
        }
        switch (phase) {
            case SPAWNING -> {
                BotManager manager = BotManager.get();
                for (int i = 0; i < BOTS_PER_TICK && !toSpawn.isEmpty(); i++) {
                    spawnBot(manager, toSpawn.poll());
                }
                keepInBoxes();
                if (toSpawn.isEmpty()) {
                    phase = Phase.BOXED;
                    ticks = 0;
                    broadcast(Component.literal("⚔ Rift Royale: " + teamOf.size() + " fighters in " + settings.teams()
                        + (settings.teamSize() == 1 ? " boxes" : " teams") + ". The boxes open in 10 seconds!")
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
                } else if (ticks % 20 == 0) {
                    actionBarAll(Component.literal("Filling the boxes · " + teamOf.size() + " fighters")
                        .withStyle(ChatFormatting.GRAY));
                }
            }
            case BOXED -> {
                keepInBoxes();
                if (ticks % 20 == 0 && ticks < BOX_TICKS) {
                    titleAll(Component.literal(String.valueOf((BOX_TICKS - ticks) / 20)).withStyle(ChatFormatting.YELLOW),
                        Component.literal("The boxes open together").withStyle(ChatFormatting.GRAY));
                }
                if (ticks >= BOX_TICKS) {
                    begin();
                }
            }
            case FIGHTING -> {
                if (ticks % 20 == 0) {
                    zoneDamage();
                    despawnDrops();
                }
                Set<Integer> alive = aliveTeams();
                if (alive.size() <= 1) {
                    finish(alive.isEmpty() ? -1 : alive.iterator().next());
                } else if (ticks % 20 == 0) {
                    String left = alive.size() + (settings.teamSize() == 1 ? " left" : " teams left · " + aliveCount() + " fighters");
                    for (ServerPlayer player : participants()) player.sendSystemMessage(hud(player, left), true);
                }
                if (!closedAnnounced && borderClosed()) {
                    closedAnnounced = true;
                    broadcast(Component.literal("⚠ The border has closed: no more respawns. Every death is final now.")
                        .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
                    titleAll(Component.literal("NO MORE RESPAWNS").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                        Component.literal("The border has closed").withStyle(ChatFormatting.GRAY));
                }
            }
            case OVER -> {
                return ticks < OVER_TICKS;
            }
        }
        return true;
    }

    /** Builds the arena, makes the teams, puts the players in their boxes, and lines up the bots to fill the rest. */
    private void setUp(List<ServerPlayer> online) {
        int teams = settings.teams();
        int size = settings.teamSize();
        if (!arena.centreBuilt()) arena.buildCentre();
        if (settings.spread() > 0) {
            host(Component.literal("Dropping " + teams + (size == 1 ? " fighters" : " teams") + " at random inside a "
                + settings.spread() + "-block border...").withStyle(ChatFormatting.GRAY));
            for (int team = 0; team < teams; team++) {
                spreadSpawns.add(team < plannedSpots.size() ? plannedSpot(plannedSpots.get(team)) : scatterSpot());
            }
        } else {
            arena.buildBoxes(teams, size, COLOURS.stream().map(Colour::glass).toList());
        }
        boolean light = settings.kit().slots().stream().noneMatch(s -> s.is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING))
            && settings.kit().slots().get(Kit.OFFHAND_SLOT).isEmpty();
        RoyaleLoot loot = new RoyaleLoot(level, random, light, settings.kit());
        arena.centreChests.forEach(pos -> fill(loot, pos, 3));
        arena.outerChests.forEach(pos -> fill(loot, pos, 2));
        plantBeacon(loot);
        if (settings.spread() > 0 && arena.isDisposable()) {
            map = new RoyaleMap(level, arena, loot, random, settings.spread(), settings.guardians());
            CarpetF.LOGGER.info("Rift Royale map: {} chests planned, {} points of interest", map.chestsPlanned(), map.pois.size());
        }

        // Nobody goes in whose own things can't be kept safe first (see PlayerRecovery).
        List<ServerPlayer> players = online.stream().filter(Royale::keepThings).limit((long) teams * size).toList();
        List<BotRoster.@Nullable Legend> lineup = legendSlots(teams * size - players.size());
        // Legends keep their names: no fresh "BotN" may take one before its legend's slot comes up (1.1.8 fix).
        lineup.forEach(l -> {
            if (l != null) reservedNames.add(l.name());
        });
        Iterator<BotRoster.@Nullable Legend> legends = lineup.iterator();
        int slot = 0;
        for (int team = 0; team < teams; team++) {
            if (size > 1) {
                makeScoreTeam(team);
            }
            Vec3 base = teamSpawn(team);
            for (int member = 0; member < size; member++, slot++) {
                SpawnPoint at = new SpawnPoint(level, base.add((member % 2) * 0.6 - 0.3, 0, (member / 2) * 0.6 - 0.3),
                    teamYaw(team), 0);
                if (slot < players.size()) {
                    ServerPlayer player = players.get(slot);
                    joined.add(player.getUUID());
                    enter(player, at);
                    addToTeam(Duel.name(player), team);
                    trim(player, team);
                } else {
                    BotRoster.@Nullable Legend legend = legends.next();
                    String name = legend != null ? legend.name() : freshName(BotManager.get());
                    // Reserve the name now so later bots don't pick it too.
                    teamOf.put(name, team);
                    members = null;
                    toSpawn.add(new Pending(name, team, at, legend));
                }
            }
        }
        BlockPos middle = arena.centre;
        broadcast(Component.literal("⚔ Rift Royale at " + middle.getX() + ", " + middle.getZ() + ": " + players.size()
            + " players, " + toSpawn.size() + " bots, " + kitLine() + ".").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        announceLegends();
        int width = settings.spread() > 0 ? settings.spread() : (int) Math.ceil(arena.outerRadius() * 2 + 80);
        zone = new carpetf.zone.Zone("royale", level, middle.getX() + 0.5, middle.getZ() + 0.5, width).storm(true);
        carpetf.zone.Zones.register(zone);
        for (ServerPlayer player : participants()) carpetf.zone.Zones.assign(player, zone);
        // A map is fresh and never used again: nothing to put back, so no journal (it would cover 25 million blocks).
        if (map == null) {
            journal = BlockJournal.start(level, Vec3.atBottomCenterOf(middle),
                settings.spread() > 0 ? width / 2 + 16 : (int) Math.ceil(arena.outerRadius() + 64), true);
        }
    }

    private static boolean keepThings(ServerPlayer player) {
        if (PlayerRecovery.store(player)) return true;
        player.sendSystemMessage(Component.literal("Your items could not be saved first, so you sit this Rift Royale out.")
            .withStyle(ChatFormatting.RED));
        return false;
    }

    private final Set<String> reservedNames = new HashSet<>();

    /** Random-spread spawns, one per team, set in setUp. */
    private final List<SpawnPoint> spreadSpawns = new ArrayList<>();

    private Vec3 teamSpawn(int team) {
        return settings.spread() > 0 ? spreadSpawns.get(team).pos() : arena.boxes.get(team).spawn();
    }

    private float teamYaw(int team) {
        return settings.spread() > 0 ? spreadSpawns.get(team).yaw() : arena.boxes.get(team).yaw();
    }

    private void host(Component message) {
        broadcast(message);
    }

    /**
     * A random dry spot inside the spread border, at least 60 blocks from the centre and 40 inside the edge, facing
     * the centre. Generates the chunk there if it doesn't exist yet.
     */
    private SpawnPoint scatterSpot() {
        double reach = settings.spread() / 2.0 - 40;
        BlockPos middle = arena.centre;
        BlockPos found = null;
        for (int attempt = 0; attempt < 12 && found == null; attempt++) {
            double a = random.nextDouble() * Math.PI * 2;
            double r = Math.sqrt(60 * 60 + random.nextDouble() * (reach * reach - 60 * 60));
            int x = middle.getX() + (int) Math.round(Math.cos(a) * r), z = middle.getZ() + (int) Math.round(Math.sin(a) * r);
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos feet = new BlockPos(x, y, z);
            if (level.getFluidState(feet.below()).isEmpty() && level.getFluidState(feet).isEmpty()) found = feet;
            else if (attempt == 11) found = feet;
        }
        Vec3 at = Vec3.atBottomCenterOf(found);
        float yaw = (float) (Math.atan2(middle.getX() + 0.5 - at.x, at.z - (middle.getZ() + 0.5)) * 180 / Math.PI);
        return new SpawnPoint(level, at, yaw, 0);
    }

    /**
     * Which bot slots go to the leaderboard's legends, spread over the teams at random: a legend for each slot that
     * gets one, null for a fresh bot.
     */
    private List<BotRoster.@Nullable Legend> legendSlots(int botSlots) {
        List<Tier> tiers = settings.randomTierPool();
        List<BotRoster.@Nullable Legend> slots = new ArrayList<>(tiers.isEmpty() || settings.tier() != null
            ? BotRoster.lineup(settings.kit(), settings.tier(), botSlots, BotManager.get()::nameFree, random)
            : BotRoster.lineup(settings.kit(), tiers::contains, botSlots, BotManager.get()::nameFree, random));
        while (slots.size() < botSlots) {
            slots.add(null);
        }
        Util.shuffle(slots, random);
        return slots;
    }

    /** Nothing has spawned yet while the slots are filled, so a fresh name also has to skip the ones already given out. */
    private String freshName(BotManager manager) {
        String name = manager.nextFreeName();
        for (int i = 1; teamOf.containsKey(name) || reservedNames.contains(name) || !manager.nameFree(name); i++) {
            name = "Bot" + i;
        }
        return name;
    }

    /** One line for all the returning legends, so a big royale doesn't flood the chat. */
    private void announceLegends() {
        List<String> back = toSpawn.stream().filter(p -> p.legend() != null)
            .map(p -> p.name() + " (" + Objects.requireNonNull(p.legend()).tier().displayName + ")").toList();
        if (back.isEmpty()) {
            return;
        }
        String shown = String.join(", ", back.subList(0, Math.min(LEGENDS_NAMED, back.size())));
        String more = back.size() > LEGENDS_NAMED ? " and " + (back.size() - LEGENDS_NAMED) + " more" : "";
        broadcast(Component.literal("★ Back from the leaderboards: " + shown + more).withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private String kitLine() {
        var tiers = settings.randomTierPool();
        String pool = tiers.isEmpty() ? BotOptions.randomTiersText() :
            String.join(", ", tiers.stream().map(tier -> tier.displayName).toList());
        return settings.kit().name() + ", bots " + (settings.tier() == null ? "of mixed tiers (" + pool + ")" : settings.tier().displayName);
    }

    /** Tells every player who is on their side; the tab-list prefix is easy to miss in a big fight. */
    private void announceTeams() {
        if (settings.teamSize() <= 1) return;
        for (ServerPlayer player : participants()) {
            String self = Duel.name(player);
            Integer team = teamOf.get(self);
            if (team == null || eliminated.contains(player.getUUID())) continue;
            List<String> mates = teamOf.entrySet().stream()
                .filter(e -> e.getValue().equals(team) && !e.getKey().equals(self))
                .map(Map.Entry::getKey).sorted().toList();
            player.sendSystemMessage(Component.literal("Your team: ")
                .append(Component.literal(teamName(team)).withStyle(colour(team).chat(), ChatFormatting.BOLD))
                .append(Component.literal(mates.isEmpty() ? " · you are alone" : " · " + String.join(", ", mates)))
                .withStyle(ChatFormatting.GRAY));
        }
    }

    private void spawnBot(BotManager manager, Pending pending) {
        // A random mix, from the tiers picked in the menu.
        List<Tier> tiers = settings.randomTierPool();
        Tier tier = settings.tier() != null ? settings.tier()
            : tiers.isEmpty() ? BotOptions.randomTier(random) : tiers.get(random.nextInt(tiers.size()));
        BotSettings bot = BotSettings.defaults().withKit(startKit).withTier(tier).withMode(BotMode.IDLE).withRespawn(false);
        if (pending.legend() != null) {
            bot = bot.withTier(pending.legend().tier()).withPersonality(pending.legend().personality());
        }
        if (manager.spawn(pending.name(), bot, pending.at()).isPresent()) {
            teamOf.remove(pending.name());
            members = null;
            return;
        }
        bots.add(pending.name());
        botSettings.put(pending.name(), bot);
        teamOf.remove(pending.name());
        members = null;
        addToTeam(pending.name(), pending.team());
        FakePlayer spawned = manager.player(pending.name());
        if (spawned != null && zone != null) carpetf.zone.Zones.assign(spawned, zone);
        if (spawned != null) {
            trim(spawned, pending.team());
        }
    }

    private void makeScoreTeam(int team) {
        Scoreboard scoreboard = server.getScoreboard();
        String id = TEAM_PREFIX + team;
        PlayerTeam old = scoreboard.getPlayerTeam(id);
        if (old != null) {
            scoreboard.removePlayerTeam(old);
        }
        Colour colour = colour(team);
        PlayerTeam scoreTeam = scoreboard.addPlayerTeam(id);
        scoreTeam.setAllowFriendlyFire(false);
        scoreTeam.setSeeFriendlyInvisibles(true);
        scoreTeam.setColor(Optional.of(colour.team()));
        scoreTeam.setDisplayName(Component.literal(teamName(team)));
        // 26.3's tab list sorts by team but no longer groups players under the team name. The prefix is
        // what actually makes a teammate identifiable in the tab list, above their head and in chat.
        scoreTeam.setPlayerPrefix(Component.literal("[" + teamName(team) + "] ").withStyle(colour.chat()));
        scoreTeam.setPlayerSuffix(Component.literal(""));
        scoreTeams.put(team, scoreTeam);
    }

    private void addToTeam(String name, int team) {
        Integer before = teamOf.put(name, team);
        members = null;
        if (before == null || !before.equals(team)) {
            if (before != null) teamSizes.merge(before, -1, Integer::sum);
            teamSizes.merge(team, 1, Integer::sum);
        }
        lives.putIfAbsent(name, settings.lives());
        PlayerTeam scoreTeam = scoreTeams.get(team);
        if (scoreTeam != null) {
            server.getScoreboard().addPlayerToTeam(name, scoreTeam);
        }
    }

    private static Colour colour(int team) {
        return COLOURS.get(team % COLOURS.size());
    }

    /** "Red", then "Red 2", "Red 3" once the 16 colours are used up. */
    private static String teamName(int team) {
        int round = team / COLOURS.size();
        return colour(team).name() + (round > 0 ? " " + (round + 1) : "");
    }

    /** The team's own armor trim: its colour's material with a pattern that changes team to team. */
    private void trim(ServerPlayer fighter, int team) {
        var materials = level.registryAccess().lookupOrThrow(Registries.TRIM_MATERIAL);
        var patterns = level.registryAccess().lookupOrThrow(Registries.TRIM_PATTERN);
        Holder<TrimMaterial> material = materials.getOrThrow(colour(team).trim());
        Holder<TrimPattern> pattern = patterns.getOrThrow(PATTERNS.get((team + team / COLOURS.size()) % PATTERNS.size()));
        ArmorTrim trim = new ArmorTrim(material, pattern);
        for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            ItemStack armor = fighter.getItemBySlot(slot);
            if (!armor.isEmpty() && armor.is(ItemTags.TRIMMABLE_ARMOR) && !trim.equals(armor.get(DataComponents.TRIM))) {
                armor.set(DataComponents.TRIM, trim);
            }
        }
    }

    private void fill(RoyaleLoot loot, BlockPos pos, int tier) {
        if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
            loot.fill(chest, tier);
        }
    }

    private void enter(ServerPlayer player, SpawnPoint at) {
        player.closeContainer();
        player.stopUsingItem();
        ownItems.put(player.getUUID(), Kit.snapshot("own", player));
        homes.put(player.getUUID(), Duel.location(player));
        modes.put(player.getUUID(), player.gameMode());
        player.setGameMode(GameType.SURVIVAL);
        Duel.move(player, at);
        startKit.apply(player);
        player.removeAllEffects();
        player.clearFire();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5);
    }

    /** Until the boxes open nobody leaves theirs (players can break glass). */
    private void keepInBoxes() {
        for (UUID id : joined) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            Integer team = player == null ? null : teamOf.get(Duel.name(player));
            if (team == null) {
                continue;
            }
            Vec3 spawn = teamSpawn(team);
            if (player.position().distanceTo(spawn) > 3) {
                Duel.move(player, new SpawnPoint(level, spawn, teamYaw(team), 0));
            }
        }
    }

    private void begin() {
        arena.openBoxes();
        BotManager manager = BotManager.get();
        bots.forEach(name -> manager.update(name, s -> s.withMode(BotMode.FFA)));
        if (zone != null) {
            // Bigger matches close in slower: 8 minutes plus a second per box, down to the colosseum.
            // A random spread closes in at about 2.5 blocks a second, so nobody is caught by a border they can't outrun.
            int shrink = SHRINK_TICKS + settings.teams() * 20;
            if (settings.spread() > 0) shrink = Math.max(shrink, (int) (settings.spread() / 2.0 / 2.5 * 20));
            zone.lerpTo(FINAL_ZONE, shrink);
        }
        phase = Phase.FIGHTING;
        ticks = 0;
        announceTeams();
        titleAll(Component.literal("GO!").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
            Component.literal("The best loot is in the middle").withStyle(ChatFormatting.GOLD));
        for (ServerPlayer player : participants()) {
            Duel.sound(player, SoundEvents.NOTE_BLOCK_PLING, 1f, 2f);
        }
    }

    private final Map<UUID, Map<ServerPlayer, Byte>> glowByViewer = new java.util.HashMap<>();
    /** Idle-bot hunt targets, refreshed every ten ticks rather than every tick. */
    private final Map<String, ServerPlayer> huntTarget = new HashMap<>();
    private final Map<String, Integer> nextHunt = new HashMap<>();

    private static void sendFlags(ServerPlayer viewer, ServerPlayer mate, byte flags) {
        var value = net.minecraft.network.syncher.SynchedEntityData.DataValue.create(
            carpetf.mixin.EntityFlagsAccessor.carpetf$flags(), flags);
        viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(mate.getId(), List.of(value)));
    }

    private void updateTeamGlow() {
        if (settings.teamSize() < 2) return;
        for (ServerPlayer viewer : participants()) {
            var visible = glowByViewer.computeIfAbsent(viewer.getUUID(), ignored -> new java.util.HashMap<>());
            PlayerTeam team = scoreTeams.get(teamOf.get(Duel.name(viewer)));
            if (team == null) continue;
            for (String name : team.getPlayers()) {
                ServerPlayer mate = server.getPlayerList().getPlayerByName(name);
                if (mate == null || mate == viewer || mate.level() != viewer.level() || !alive(name)) continue;
                byte flags = mate.getEntityData().get(carpetf.mixin.EntityFlagsAccessor.carpetf$flags());
                Byte previous = visible.put(mate, flags);
                if (previous == null || previous != flags || ticks % 5 == 0) sendFlags(viewer, mate, (byte) (flags | 0x40));
            }
            visible.keySet().removeIf(mate -> {
                if (mate.level() == viewer.level() && mate.isAlive() && alive(Duel.name(mate))) return false;
                sendFlags(viewer, mate, mate.getEntityData().get(carpetf.mixin.EntityFlagsAccessor.carpetf$flags()));
                return true;
            });
        }
    }

    private void clearViewerGlow(ServerPlayer viewer) {
        var visible = glowByViewer.remove(viewer.getUUID());
        if (visible != null) visible.keySet().forEach(mate ->
            sendFlags(viewer, mate, mate.getEntityData().get(carpetf.mixin.EntityFlagsAccessor.carpetf$flags())));
    }

    private void eliminate(ServerPlayer player) {
        eliminated.add(player.getUUID());
        player.getInventory().clearContent();
        player.setHealth(player.getMaxHealth());
        player.removeAllEffects();
        player.clearFire();
        // A ghost (1.1.8): watches with hotbar items, invisible to everyone still fighting.
        carpetf.spectate.Ghosts.make(player, new carpetf.spectate.Ghosts.Watch() {
            @Override
            public List<ServerPlayer> fighters() {
                return fightersAlive();
            }

            @Override
            public void leave(ServerPlayer ghost) {
                leaveCurrent(ghost);
            }

            @Override
            public String title() {
                return "the Rift Royale";
            }
        });
        String killer = player.getKillCredit() instanceof ServerPlayer k ? " by " + Duel.name(k) : "";
        broadcast(Component.literal("☠ " + Duel.name(player) + " was eliminated" + killer + " · " + aliveCount() + " left")
            .withStyle(ChatFormatting.RED));
    }

    private void finish(int team) {
        phase = Phase.OVER;
        fightTicks = ticks;
        ticks = 0;
        if (team < 0) {
            broadcast(Component.literal("The Rift Royale ended with no winner.").withStyle(ChatFormatting.GOLD));
            results();
            return;
        }
        teamPlace.put(team, 1);
        Colour colour = colour(team);
        List<String> winners = teamOf.entrySet().stream().filter(e -> e.getValue() == team).map(Map.Entry::getKey).toList();
        String who = settings.teamSize() > 1 ? "Team " + teamName(team) + " (" + String.join(", ", winners) + ")"
            : String.join(", ", winners);
        broadcast(Component.literal("🏆 " + who + " won the Rift Royale!").withStyle(colour.chat(), ChatFormatting.BOLD));
        titleAll(Component.literal("VICTORY").withStyle(colour.chat(), ChatFormatting.BOLD),
            Component.literal(who).withStyle(ChatFormatting.GRAY));
        for (String name : winners) {
            ServerPlayer winner = server.getPlayerList().getPlayerByName(name);
            if (winner != null) {
                Leaderboard.win(settings.kit(), winner);
            }
            if (winner != null && winner.isAlive()) {
                Vec3 at = winner.position();
                level.sendParticles(ParticleTypes.FIREWORK, at.x, at.y + 2, at.z, 60, 0.6, 0.6, 0.6, 0.15);
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, at.x, at.y + 1, at.z, 80, 0.5, 1, 0.5, 0.5);
            }
        }
        results();
    }

    /** A fighter (player or bot) is out: credits the kill, and places the team if it was the last one standing. */
    private void knockedOut(ServerPlayer victim) {
        String name = Duel.name(victim);
        Integer team = teamOf.get(name);
        stats.breakCombo(victim);
        if (victim.getKillCredit() instanceof ServerPlayer killer && killer != victim && inMatch(killer)
            && !Objects.equals(teamOf.get(Duel.name(killer)), team)) {
            kills.merge(Duel.name(killer), 1, Integer::sum);
            Leaderboard.kill(settings.kit(), killer, victim);
        } else {
            Leaderboard.death(settings.kit(), victim);
        }
        if (team == null) {
            return;
        }
        Set<Integer> others = new HashSet<>();
        teamOf.forEach((fighter, t) -> {
            if (!fighter.equals(name) && alive(fighter)) {
                others.add(t);
            }
        });
        if (!others.contains(team)) {
            teamPlace.putIfAbsent(team, others.size() + 1);
        }
    }

    /** The results, like the FFA's: everyone gets the leaders, and each player their own line. */
    private void results() {
        if (resultsShown) {
            return;
        }
        resultsShown = true;
        int seconds = fightTicks / 20;
        int knockouts = kills.values().stream().mapToInt(Integer::intValue).sum();
        broadcast(Component.literal(String.format(Locale.ROOT, "Rift Royale results · %d fighters · %d kills · %d:%02d",
            teamOf.size(), knockouts, seconds / 60, seconds % 60)).withStyle(ChatFormatting.GOLD));
        String topKills = CombatStats.topThree(kills.entrySet().stream(), Map.Entry::getValue, Map.Entry::getKey);
        broadcast(Component.literal(topKills.isEmpty() ? "No kills" : "Top kills · " + topKills));
        String topDamage = CombatStats.topThree(damage.entrySet().stream(), e -> Math.round(e.getValue() / 2), Map.Entry::getKey);
        if (!topDamage.isEmpty()) {
            broadcast(Component.literal("Most damage (hearts) · " + topDamage));
        }
        stats.leaders().ifPresent(line -> broadcast(Component.literal(line)));
        for (UUID id : joined) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                continue;
            }
            String name = Duel.name(player);
            Integer place = teamOf.containsKey(name) ? teamPlace.get(teamOf.get(name)) : null;
            String placed = place == null ? "" : "#" + place + " of " + settings.teams() + " · ";
            player.sendSystemMessage(Component.literal(String.format(Locale.ROOT, "%s%d kills · %.1f ❤ dealt",
                placed, kills.getOrDefault(name, 0), damage.getOrDefault(name, 0f) / 2)).withStyle(ChatFormatting.YELLOW));
            player.sendSystemMessage(Component.literal(stats.line(player)));
        }
    }

    /** The zone hurts everyone outside it the same: 3 hearts a second while it moves, 5 once it's still. */
    private void zoneDamage() {
        if (zone == null) {
            return;
        }
        float damage = zone.moving() ? ZONE_DAMAGE_MOVING : ZONE_DAMAGE_STILL;
        var worldBorder = zone.border();
        for (String name : teamOf.keySet()) {
            ServerPlayer fighter = bots.contains(name) ? BotManager.get().player(name) : server.getPlayerList().getPlayerByName(name);
            if (fighter != null && fighter.isAlive() && alive(name) && !worldBorder.isWithinBounds(fighter.getBoundingBox())) {
                fighter.hurtServer(level, level.damageSources().outOfBorder(), damage);
            }
        }
    }

    /** Drops in the arena don't pile up: most vanish after 15 seconds, pearls after a minute. */
    private void despawnDrops() {
        if (map != null) {
            for (net.minecraft.world.entity.Entity e : level.getAllEntities()) {
                if (e instanceof net.minecraft.world.entity.item.ItemEntity item) {
                    int life = item.getItem().is(net.minecraft.world.item.Items.ENDER_PEARL) ? PEARL_LIFE : DROP_LIFE;
                    if (item.getAge() < VANILLA_ITEM_LIFE - life) {
                        ((carpetf.mixin.ItemEntityAccessor) item).carpetf$setAge(VANILLA_ITEM_LIFE - life);
                    }
                }
            }
            return;
        }
        double reach = arena.outerRadius() + 80;
        Vec3 middle = Vec3.atBottomCenterOf(arena.centre);
        var box = new net.minecraft.world.phys.AABB(middle.x - reach, level.getMinY(), middle.z - reach,
            middle.x + reach, level.getMaxY(), middle.z + reach);
        for (net.minecraft.world.entity.item.ItemEntity item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box)) {
            int life = item.getItem().is(net.minecraft.world.item.Items.ENDER_PEARL) ? PEARL_LIFE : ITEM_LIFE;
            if (item.getAge() < VANILLA_ITEM_LIFE - life) {
                ((carpetf.mixin.ItemEntityAccessor) item).carpetf$setAge(VANILLA_ITEM_LIFE - life);
            }
        }
    }

    /**
     * Teammates stick together: a bot helps whoever a teammate is fighting, and walks back to the team when it has
     * drifted away. @return true if it used the tick
     */
    private boolean withTeam(FakePlayer bot, BotBrain brain) {
        Integer team = teamOf.get(Duel.name(bot));
        if (team == null || !hasMates(Duel.name(bot))) {
            return false;
        }
        ServerPlayer nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (String name : members(team)) {
            if (name.equals(Duel.name(bot)) || !alive(name)) {
                continue;
            }
            ServerPlayer mate = bots.contains(name) ? BotManager.get().player(name)
                : server.getPlayerList().getPlayerByName(name);
            if (mate == null) {
                continue;
            }
            ServerPlayer enemy = enemyOf(mate);
            if (enemy != null && enemy.distanceTo(bot) < 40 && mayTarget(bot, enemy)) {
                brain.assist(enemy);
                if (brain.target() == enemy) return false;
            }
            double dist = mate.distanceTo(bot);
            if (nearest == null || (nearest instanceof FakePlayer && !(mate instanceof FakePlayer))
                || ((nearest instanceof FakePlayer) == (mate instanceof FakePlayer) && dist < nearestDist)) {
                nearestDist = dist;
                nearest = mate;
            }
        }
        if (nearest != null && nearestDist > (nearest instanceof FakePlayer ? 10 : 6)) {
            brain.roam.travel(nearest.position());
            return true;
        }
        if (nearest != null && !(nearest instanceof FakePlayer) && brain.target() == null) {
            // Keep a moving guard position near the leader while there is nobody to fight.
            double angle = bot.getId() * 2.4 + (ticks / 60) * Math.PI / 2;
            Vec3 guard = nearest.position().add(4 * Math.cos(angle), 0, 4 * Math.sin(angle));
            if (bot.position().subtract(guard).horizontalDistanceSqr() > 2.25) {
                brain.walkTo(guard);
                return true;
            }
        }
        return false;
    }

    /** Everyone back to how they were, the bots gone, the arena unbuilt, the border restored. */
    private void cleanup() {
        for (UUID id : new ArrayList<>(joined)) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                attempt("giving " + Duel.name(player) + " their things back", () -> restorePlayer(player));
            }
        }
        BotManager manager = BotManager.get();
        attempt("removing the bots", () -> bots.forEach(manager::remove));
        attempt("removing the guardians", () -> {
            if (map != null) map.removeGuardians();
        });
        attempt("releasing chunks", this::releaseTickets);
        attempt("handing the map back", () -> {
            if (worlds != null && arena.isDisposable()) worlds.finished(level, arena.centre, settings.spread());
        });
        huntTarget.clear();
        nextHunt.clear();
        attempt("removing the teams", () -> {
            Scoreboard scoreboard = server.getScoreboard();
            scoreTeams.values().forEach(team -> {
                if (scoreboard.getPlayerTeam(team.getName()) != null) {
                    scoreboard.removePlayerTeam(team);
                }
            });
        });
        attempt("removing the border", () -> {
            if (zone != null) carpetf.zone.Zones.unregister(zone);
        });
        attempt("putting blocks back", () -> {
            if (journal != null) journal.restore();
        });
        attempt("removing the arena", arena::restore);
        CarpetF.LOGGER.info("Rift Royale cleaned up");
    }

    private void leave(ServerPlayer player, boolean announce) {
        restorePlayer(player);
        joined.remove(player.getUUID());
        if (announce) {
            broadcast(Component.literal(Duel.name(player) + " left the Rift Royale").withStyle(ChatFormatting.GRAY));
        }
    }

    private void restorePlayer(ServerPlayer player) {
        clearViewerGlow(player);
        carpetf.spectate.Ghosts.release(player);
        player.removeEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING);
        carpetf.zone.Zones.release(player);
        UUID id = player.getUUID();
        Kit own = ownItems.remove(id);
        if (own == null) {
            PlayerRecovery.discard(id);
            return;
        }
        if (!player.isAlive()) {
            // On the death screen: whatever they got now would be gone after it. PlayerRecovery gives it back then.
            homes.remove(id);
            eliminated.remove(id);
            return;
        }
        player.stopUsingItem();
        player.closeContainer();
        player.setGameMode(modes.getOrDefault(id, GameType.SURVIVAL));
        SpawnPoint home = homes.remove(id);
        if (home != null) {
            Duel.move(player, home);
        }
        own.apply(player);
        player.removeAllEffects();
        player.clearFire();
        player.setHealth(player.getMaxHealth());
        eliminated.remove(id);
        PlayerRecovery.finish(player);
    }

    /** A bot opening a chest takes what's in it, and puts on any better armor or sword. */
    /** Chests each bot has looted: it doesn't go back to one (what didn't fit stays there for others). */
    private final Map<String, Set<BlockPos>> looted = new HashMap<>();

    private Set<BlockPos> lootedBy(String bot) {
        return looted.computeIfAbsent(bot, k -> new HashSet<>());
    }

    private void loot(FakePlayer bot, ChestBlockEntity chest) {
        bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
        lootedBy(Duel.name(bot)).add(chest.getBlockPos().immutable());
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack stack = chest.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            // Take what fits; what doesn't stays in the chest for the next one (1.1.10: full-kit bots used to drop it
            // all on the ground next to the chest).
            ItemStack left = stack.copy();
            if (!upgrade(bot, left)) bot.getInventory().add(left);
            else left = ItemStack.EMPTY;
            chest.setItem(i, left.isEmpty() ? ItemStack.EMPTY : left);
        }
        chest.setChanged();
    }

    /** Netherite armor goes on over diamond (keeping the team's trim); a netherite sword takes the diamond one's slot. */
    private boolean upgrade(FakePlayer bot, ItemStack stack) {
        var equippable = stack.get(DataComponents.EQUIPPABLE);
        boolean netherite = stack.getItem().toString().contains("netherite");
        if (netherite && equippable != null && equippable.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
            ItemStack worn = bot.getItemBySlot(equippable.slot());
            if (!worn.getItem().toString().contains("netherite")) {
                ArmorTrim trim = worn.get(DataComponents.TRIM);
                if (trim != null) {
                    stack.set(DataComponents.TRIM, trim);
                }
                bot.setItemSlot(equippable.slot(), stack);
                if (!worn.isEmpty()) {
                    bot.getInventory().add(worn);
                }
                return true;
            }
        }
        if (netherite && ItemKinds.isSword(stack)) {
            Container inv = bot.getInventory();
            for (int i = 0; i < 36; i++) {
                ItemStack old = inv.getItem(i);
                if (ItemKinds.isSword(old) && !old.getItem().toString().contains("netherite")) {
                    inv.setItem(i, stack);
                    bot.getInventory().add(old);
                    return true;
                }
            }
        }
        return false;
    }

    private boolean closedAnnounced;
    /** Map mode: blocks fighters placed; only those (and plants) can be broken, the ground can't (1.1.8 playtest). */
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet placedBlocks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    /** Called for every block placed with an item. */
    public static void placed(net.minecraft.world.level.Level level, BlockPos pos) {
        if (current != null && current.map != null && current.level == level) current.placedBlocks.add(pos.asLong());
    }

    /** Whether a player may break this block: in a map Royale only what fighters placed, plants and the like. */
    public static boolean mayBreak(ServerPlayer player, BlockPos pos) {
        if (current == null || current.map == null || player.level() != current.level || player instanceof FakePlayer
            || player.isCreative()) return true;
        if (current.placedBlocks.contains(pos.asLong())) return true;
        var state = current.level.getBlockState(pos);
        return state.getDestroySpeed(current.level, pos) == 0 || state.getCollisionShape(current.level, pos).isEmpty();
    }

    /** The border has shrunk all the way: from then on nobody respawns. */
    private boolean borderClosed() {
        return phase == Phase.FIGHTING && zone != null && !zone.moving() && zone.borderHalf() <= FINAL_ZONE / 2 + 1;
    }

    /** The action bar: who's left, and where the centre is from here (distance and compass direction), and the border. */
    private Component hud(ServerPlayer player, String left) {
        Vec3 middle = Vec3.atBottomCenterOf(arena.centre);
        double dx = middle.x - player.getX(), dz = middle.z - player.getZ();
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
        String[] dirs = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        // Minecraft: +z is south, +x is east; atan2(-dx, dz) is the yaw of the direction, 0 = south
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));
        String dir = dirs[Math.floorMod((int) Math.round(yaw / 45.0), 8)];
        String centre = dist < 8 ? "at the centre" : "centre " + dist + "m " + dir;
        String border = zone == null ? "" : " · border " + (int) Math.round(zone.borderHalf() * 2);
        Integer lives = this.lives.get(Duel.name(player));
        String life = lives == null || settings.lives() <= 1 ? "" : " · " + lives + (lives == 1 ? " life" : " lives");
        return Component.literal(left + " · " + centre + border + life).withStyle(ChatFormatting.GOLD);
    }

    // --- map mode: preparing (1.1.8) ---

    /** Plans the spawn spots and starts loading the arena and those spots, without blocking the server. */
    private void prepare(List<ServerPlayer> online) {
        phase = Phase.PREPARING;
        ticks = 0;
        waiting = new ArrayList<>(online);
        double reach = settings.spread() / 2.0 - 60;
        BlockPos middle = arena.centre;
        for (int team = 0; team < settings.teams(); team++) {
            double a = random.nextDouble() * Math.PI * 2;
            double inner = RoyaleArena.FLAT_RADIUS + 60;
            double r = Math.sqrt(inner * inner + random.nextDouble() * (reach * reach - inner * inner));
            int x = middle.getX() + (int) Math.round(Math.cos(a) * r), z = middle.getZ() + (int) Math.round(Math.sin(a) * r);
            // The middle of a chunk, so the one chunk loaded for it is all round the spawn.
            plannedSpots.add(new BlockPos((x & ~15) + 8, 0, (z & ~15) + 8));
        }
        int r = (RoyaleArena.FLAT_RADIUS + 24) >> 4;
        for (int cx = (middle.getX() >> 4) - r; cx <= (middle.getX() >> 4) + r; cx += 3) {
            for (int cz = (middle.getZ() >> 4) - r; cz <= (middle.getZ() >> 4) + r; cz += 3) {
                tickets.add(new net.minecraft.world.level.ChunkPos(cx, cz));
            }
        }
        int centreTickets = tickets.size();
        if (pregenerate) {
            int half = settings.spread() / 2;
            int cx0 = (middle.getX() - half) >> 4, cz0 = (middle.getZ() - half) >> 4;
            int cx1 = (middle.getX() + half) >> 4, cz1 = (middle.getZ() + half) >> 4;
            for (int cx = cx0 + 2; cx - 2 <= cx1; cx += 5) {
                for (int cz = cz0 + 2; cz - 2 <= cz1; cz += 5) pregenTiles.add(new net.minecraft.world.level.ChunkPos(cx, cz));
            }
        }
        plannedSpots.forEach(spot -> tickets.add(new net.minecraft.world.level.ChunkPos(spot.getX() >> 4, spot.getZ() >> 4)));
        broadcast(Component.literal("⚔ A Rift Royale is being prepared: a fresh " + settings.spread() + "-block map with "
            + settings.lives() + (settings.lives() == 1 ? " life" : " lives") + " each. Everyone in the lobby goes in shortly.")
            .withStyle(ChatFormatting.GOLD));
        CarpetF.LOGGER.info("Rift Royale map at {} in {}: loading {} arena tiles and {} spawns", middle.toShortString(),
            level.dimension().identifier(), centreTickets, plannedSpots.size());
    }

    /** Keeps loading (a few tickets a tick); when everything is in, builds the arena and lets everyone in. */
    private boolean prepareTick() {
        loading.removeIf(java.util.concurrent.CompletableFuture::isDone);
        if (nextPregen < pregenTiles.size() || !pregenLoading.isEmpty()) {
            // The whole map first, 5x5-chunk tiles, each let go once generated (it is saved and unloads).
            pregenLoading.removeIf(e -> {
                if (!e.getValue().isDone()) return false;
                level.getChunkSource().removeTicketWithRadius(Objects.requireNonNull(ticket), e.getKey(), 2);
                return true;
            });
            long until = System.nanoTime() + 6_000_000L;
            while (nextPregen < pregenTiles.size() && pregenLoading.size() < 12 && System.nanoTime() < until) {
                net.minecraft.world.level.ChunkPos pos = pregenTiles.get(nextPregen++);
                pregenLoading.add(java.util.Map.entry(pos, level.getChunkSource().addTicketAndLoadWithRadius(ticket, pos, 2)));
            }
            if (ticks % 20 == 0) {
                int pct = (int) (100.0 * (nextPregen - pregenLoading.size()) / pregenTiles.size());
                for (ServerPlayer p : waiting) {
                    if (!p.isRemoved()) p.sendSystemMessage(Component.literal("Generating the Rift Royale map · " + pct + "%")
                        .withStyle(ChatFormatting.GRAY), true);
                }
            }
            if (nextPregen >= pregenTiles.size() && pregenLoading.isEmpty()) {
                CarpetF.LOGGER.info("Rift Royale map generated: {} tiles in {} s", pregenTiles.size(), ticks / 20);
                // Give spawn-ticket loading its own preparation budget after the full map is ready.
                ticks = 0;
            }
            return ticks < 20 * 900;
        }
        int centreTiles = tickets.size() - plannedSpots.size();
        for (int i = 0; i < 16 && nextTicket < tickets.size() && loading.size() < 48; i++, nextTicket++) {
            net.minecraft.world.level.ChunkPos pos = tickets.get(nextTicket);
            loading.add(level.getChunkSource().addTicketAndLoadWithRadius(Objects.requireNonNull(ticket), pos,
                nextTicket < centreTiles ? 1 : 0));
        }
        if (ticks % 20 == 0) {
            int pct = tickets.isEmpty() ? 100 : (int) (100.0 * (nextTicket - loading.size()) / tickets.size());
            for (ServerPlayer p : waiting) {
                if (!p.isRemoved()) p.sendSystemMessage(Component.literal("Preparing the Rift Royale map · " + pct + "%")
                    .withStyle(ChatFormatting.GRAY), true);
            }
        }
        if (nextTicket < tickets.size() || !loading.isEmpty()) {
            return ticks < 20 * 180;
        }
        // Build the colosseum 20 ms a tick, so the lobby doesn't feel it.
        if (!arena.buildCentreStep(System.nanoTime() + 20_000_000L)) {
            return ticks < 20 * 240;
        }
        // 3, 2, 1 in the lobby before everyone is taken in (1.1.8 playtest).
        if (countdownAt < 0) countdownAt = ticks;
        int since = ticks - countdownAt;
        if (since < 60) {
            if (since % 20 == 0) {
                for (ServerPlayer p : waiting) {
                    if (p.isRemoved()) continue;
                    p.connection.send(new ClientboundSetTitlesAnimationPacket(0, 20, 4));
                    p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("Rift Royale").withStyle(ChatFormatting.GOLD)));
                    p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(String.valueOf(3 - since / 20))
                        .withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD)));
                    Duel.sound(p, SoundEvents.NOTE_BLOCK_PLING, 1f, 1f);
                }
            }
            return true;
        }
        long t0 = System.nanoTime();
        phase = Phase.SPAWNING;
        ticks = 0;
        setUp(waiting.stream().filter(p -> !p.isRemoved() && eligible.test(p) && !BotManager.get().inMatch(p)).toList());
        CarpetF.LOGGER.info("Rift Royale map built in {} ms", (System.nanoTime() - t0) / 1_000_000);
        waiting = List.of();
        return true;
    }

    private void releaseTickets() {
        if (ticket == null) return;
        for (var e : pregenLoading) level.getChunkSource().removeTicketWithRadius(ticket, e.getKey(), 2);
        pregenLoading.clear();
        int centreTiles = tickets.size() - plannedSpots.size();
        for (int i = 0; i < nextTicket; i++) {
            level.getChunkSource().removeTicketWithRadius(ticket, tickets.get(i), i < centreTiles ? 1 : 0);
        }
        nextTicket = 0;
        tickets.clear();
    }

    /** A planned spawn on its (loaded) chunk: the ground there, facing the middle. */
    private SpawnPoint plannedSpot(BlockPos plan) {
        BlockPos middle = arena.centre;
        BlockPos found = null;
        for (int dx = -6; dx <= 6 && found == null; dx += 3) {
            for (int dz = -6; dz <= 6 && found == null; dz += 3) {
                int x = plan.getX() + dx, z = plan.getZ() + dz;
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos feet = new BlockPos(x, y, z);
                if (level.getFluidState(feet.below()).isEmpty() && level.getFluidState(feet).isEmpty()) found = feet;
            }
        }
        if (found == null) {
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, plan.getX(), plan.getZ());
            found = new BlockPos(plan.getX(), y, plan.getZ());
        }
        Vec3 at = Vec3.atBottomCenterOf(found);
        float yaw = (float) (Math.atan2(middle.getX() + 0.5 - at.x, at.z - (middle.getZ() + 0.5)) * 180 / Math.PI);
        return new SpawnPoint(level, at, yaw, 0);
    }

    // --- lives and respawning (1.1.8) ---

    /** A fighter with lives to spare: the kill counts, the loot drops, and they come back from the sky. */
    private void loseLife(ServerPlayer victim) {
        String name = Duel.name(victim);
        int left = lives.merge(name, -1, Integer::sum);
        stats.breakCombo(victim);
        ServerPlayer killer = victim.getKillCredit() instanceof ServerPlayer k && k != victim && inMatch(k)
            && !Objects.equals(teamOf.get(Duel.name(k)), teamOf.get(name)) ? k : null;
        if (killer != null) {
            kills.merge(Duel.name(killer), 1, Integer::sum);
            Leaderboard.kill(settings.kit(), killer, victim);
        } else {
            Leaderboard.death(settings.kit(), victim);
        }
        dropLoot(victim);
        respawn(victim, null);
        if (!(victim instanceof FakePlayer)) {
            victim.connection.send(new ClientboundSetTitlesAnimationPacket(0, 40, 10));
            victim.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(left + (left == 1 ? " life" : " lives")
                + " left").withStyle(ChatFormatting.GRAY)));
            victim.connection.send(new ClientboundSetTitleTextPacket(Component.literal("You died").withStyle(ChatFormatting.RED)));
            victim.sendSystemMessage(Component.literal("☠ You died" + (killer != null ? " to " + Duel.name(killer) : "") + " · "
                + left + (left == 1 ? " life" : " lives") + " left. Back in from the sky with your starting kit.")
                .withStyle(ChatFormatting.RED));
        }
    }

    /** What the fighter picked up (anything beyond the starting kit) drops where they died. */
    private void dropLoot(ServerPlayer victim) {
        List<ItemStack> kit = new ArrayList<>();
        for (ItemStack s : startKit.slots()) if (!s.isEmpty()) kit.add(s.copy());
        var inv = victim.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            ItemStack left = stack.copy();
            for (ItemStack k : kit) {
                if (k.isEmpty() || left.isEmpty() || !ItemStack.isSameItem(k, left)) continue;
                int take = Math.min(k.getCount(), left.getCount());
                k.shrink(take);
                left.shrink(take);
            }
            if (!left.isEmpty() && !isBeacon(left)) {
                victim.drop(left, true, net.minecraft.util.Prediction.SERVER_ONLY);
            } else if (!left.isEmpty()) {
                victim.drop(left, true, net.minecraft.util.Prediction.SERVER_ONLY);
            }
        }
        inv.clearContent();
    }

    /**
     * Back in: the starting kit, full health, at a random spot inside the border (or near {@code near}) high in the
     * air, with slow falling until they land.
     */
    private void respawn(ServerPlayer fighter, @Nullable Vec3 near) {
        fighter.stopUsingItem();
        fighter.closeContainer();
        fighter.getInventory().clearContent();
        startKit.apply(fighter);
        trim(fighter, teamOf.getOrDefault(Duel.name(fighter), 0));
        fighter.removeAllEffects();
        fighter.clearFire();
        fighter.setHealth(fighter.getMaxHealth());
        fighter.setAbsorptionAmount(0);
        fighter.getFoodData().setFoodLevel(20);
        fighter.getFoodData().setSaturation(5);
        fighter.fallDistance = 0;
        fighter.setDeltaMovement(Vec3.ZERO);
        Vec3 at = skySpot(near);
        fighter.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING,
            -1, 0, false, false, true));
        Duel.move(fighter, new SpawnPoint(level, at, random.nextFloat() * 360 - 180, 20));
        falling.add(Duel.name(fighter));
        if (fighter instanceof FakePlayer bot) bot.brain().cancelAction();
    }

    /** A random spot inside the border (near the given point if any), on a loaded chunk if possible, 40 blocks up. */
    private Vec3 skySpot(@Nullable Vec3 near) {
        Vec3 middle = Vec3.atBottomCenterOf(arena.centre);
        double half = zone != null ? zone.borderHalf() * 0.85 : 60;
        for (int attempt = 0; attempt < 24; attempt++) {
            double x, z;
            if (near != null) {
                x = near.x + (random.nextDouble() - 0.5) * 30;
                z = near.z + (random.nextDouble() - 0.5) * 30;
            } else {
                x = middle.x + (random.nextDouble() * 2 - 1) * half;
                z = middle.z + (random.nextDouble() * 2 - 1) * half;
            }
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (!level.getChunkSource().hasChunk(bx >> 4, bz >> 4) && attempt < 20) continue;
            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
            return new Vec3(bx + 0.5, Math.min(level.getMaxY() - 4, ground + 40), bz + 0.5);
        }
        return middle.add(0, 60, 0);
    }

    /** Slow falling comes off once they're down. */
    private void land() {
        for (java.util.Iterator<String> it = falling.iterator(); it.hasNext(); ) {
            String name = it.next();
            ServerPlayer p = bots.contains(name) ? BotManager.get().player(name) : server.getPlayerList().getPlayerByName(name);
            if (p == null || !p.isAlive()) {
                it.remove();
            } else if (p.onGround() || p.isInWater() || p.isPassenger()) {
                p.removeEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING);
                it.remove();
            }
        }
    }

    /** The weaker starting kit: one material down (netherite to diamond, diamond to iron), no totems, half the extras. */
    /** Golden apples a weaker kit carries at most, all stacks together. */
    static final int WEAKER_GAPPLES = 16;

    /**
     * The weaker starting kit (1.1.10, the user found 1.1.8's far too strong): one material down (netherite to diamond,
     * diamond to iron), every enchantment at level I and no Mending, no totems, enchanted golden apples become plain
     * ones and at most 16 golden apples in all, every other potion, and half of any other stack.
     */
    public static Kit weaker(Kit kit) {
        List<ItemStack> slots = new ArrayList<>();
        int gapples = 0;
        int potions = 0;
        for (ItemStack s : kit.slots()) {
            if (s.isEmpty() || s.is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING)) {
                slots.add(ItemStack.EMPTY);
                continue;
            }
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
            ItemStack out = s.copy();
            String down = id.startsWith("netherite_") ? "diamond_" + id.substring(10)
                : id.startsWith("diamond_") ? "iron_" + id.substring(8) : null;
            if (down != null) {
                var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.Identifier.withDefaultNamespace(down));
                if (item.isPresent()) out = s.transmuteCopy(item.get(), s.getCount());
            }
            if (out.is(net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE) || out.is(net.minecraft.world.item.Items.GOLDEN_APPLE)) {
                int take = Math.min(out.getCount(), WEAKER_GAPPLES - gapples);
                gapples += take;
                slots.add(take <= 0 ? ItemStack.EMPTY : new ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, take));
                continue;
            }
            if (out.has(DataComponents.POTION_CONTENTS)) {
                slots.add(potions++ % 2 == 0 ? out : ItemStack.EMPTY);
                continue;
            }
            net.minecraft.world.item.enchantment.EnchantmentHelper.updateEnchantments(out, e -> {
                e.removeIf(h -> h.is(net.minecraft.world.item.enchantment.Enchantments.MENDING));
                for (var h : List.copyOf(e.keySet())) e.set(h, 1);
            });
            if (out.getMaxStackSize() > 1 && out.getCount() > 1) out.setCount(Math.max(1, out.getCount() / 2));
            slots.add(out);
        }
        return new Kit(kit.name() + " (weaker)", slots);
    }

    // --- bots teaming up when they meet (1.1.8) ---

    /**
     * In solos, two bots that meet while neither is fighting may decide to stick together (a "chill" meeting): the
     * smaller side joins the bigger one, up to three. They stop doing it once only a few teams are left.
     */
    private void teamUp() {
        if (aliveTeams().size() <= 4) return;
        BotManager manager = BotManager.get();
        List<FakePlayer> calm = new ArrayList<>();
        for (String name : bots) {
            FakePlayer bot = manager.player(name);
            if (bot == null || !bot.isAlive() || bot.currentTarget() != null
                || bot.tickCount - bot.getLastHurtByMobTimestamp() < 200 && bot.getLastHurtByMob() != null) continue;
            calm.add(bot);
        }
        for (int i = 0; i < calm.size(); i++) {
            FakePlayer a = calm.get(i);
            for (int j = i + 1; j < calm.size(); j++) {
                FakePlayer b = calm.get(j);
                if (a.distanceToSqr(b) > 16 * 16) continue;
                Integer ta = teamOf.get(Duel.name(a)), tb = teamOf.get(Duel.name(b));
                if (ta == null || tb == null || ta.equals(tb)) continue;
                long key = Math.min(a.getId(), b.getId()) * 1_000_003L + Math.max(a.getId(), b.getId());
                if (!met.add(key)) continue;
                int sa = teamSizes.getOrDefault(ta, 1), sb = teamSizes.getOrDefault(tb, 1);
                if (sa + sb > 3 || humanOn(ta) || humanOn(tb)) continue;
                // "Chill" bots (personality) are likelier to get along, aggressive ones less.
                Personality pa = a.settings().personality(), pb = b.settings().personality();
                float chill = 0.08f + 0.05f * (pa.chill() + pb.chill()) - 0.02f * (pa.aggression() + pb.aggression());
                if (random.nextFloat() >= Math.max(0.05f, chill)) continue;
                int into = sa >= sb ? ta : tb, from = sa >= sb ? tb : ta;
                if (!scoreTeams.containsKey(into)) {
                    makeScoreTeam(into);
                    teamOf.forEach((n, t) -> {
                        if (t == into) server.getScoreboard().addPlayerToTeam(n, scoreTeams.get(into));
                    });
                }
                for (String n : new ArrayList<>(teamOf.keySet())) {
                    if (teamOf.get(n) == from) addToTeam(n, into);
                }
                teamPlace.remove(from);
                CarpetF.LOGGER.debug("Rift Royale: {} and {} teamed up", Duel.name(a), Duel.name(b));
            }
        }
    }

    private boolean humanOn(int team) {
        for (Map.Entry<String, Integer> e : teamOf.entrySet()) {
            if (e.getValue() == team && !bots.contains(e.getKey())) return true;
        }
        return false;
    }

    /** Everyone in this team, dead or alive. Every bot asks every tick, so it doesn't go through all fighters. */
    private List<String> members(int team) {
        if (members == null) {
            Map<Integer, List<String>> built = new HashMap<>();
            teamOf.forEach((name, t) -> built.computeIfAbsent(t, k -> new ArrayList<>()).add(name));
            members = built;
        }
        return members.getOrDefault(team, List.of());
    }

    private boolean hasMates(String name) {
        Integer team = teamOf.get(name);
        return team != null && (settings.teamSize() > 1 || teamSizes.getOrDefault(team, 1) > 1);
    }

    /** Every fighter still in (players and bots), for ghosts and guardians. */
    private List<ServerPlayer> fightersAlive() {
        List<ServerPlayer> out = new ArrayList<>();
        BotManager manager = BotManager.get();
        for (String name : teamOf.keySet()) {
            if (!alive(name)) continue;
            ServerPlayer p = bots.contains(name) ? manager.player(name) : server.getPlayerList().getPlayerByName(name);
            if (p != null) out.add(p);
        }
        return out;
    }

    private @Nullable Kit guardianKitCache;

    /** The guardians' gear: the mace kit (elytra, rockets, pearls, a maxed mace) at its best. */
    private Kit guardianKit() {
        if (guardianKitCache == null) {
            guardianKitCache = KitRegistry.find("mace").orElse(KitRegistry.withMace(settings.kit()));
        }
        return guardianKitCache;
    }

    // --- the revive beacon (1.1.8) ---

    private static final String BEACON_TAG = "carpetf_revive";

    /** One rare revive beacon, in one of the temple's chests in the middle. */
    private void plantBeacon(RoyaleLoot loot) {
        List<BlockPos> temple = arena.centreChests.subList(0, Math.min(8, arena.centreChests.size()));
        if (temple.isEmpty()) return;
        if (level.getBlockEntity(temple.get(random.nextInt(temple.size()))) instanceof ChestBlockEntity chest) {
            loot.plant(chest, reviveBeacon());
        }
    }

    public static ItemStack reviveBeacon() {
        ItemStack stack = new ItemStack(net.minecraft.world.item.Items.NETHER_STAR);
        stack.set(DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.withDefaultNamespace("beacon"));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Revive Beacon")
            .withStyle(st -> st.withColor(ChatFormatting.AQUA).withItalic(false).withBold(true)));
        stack.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(
            Component.literal("Right-click: every teammate who is out comes back").withStyle(st -> st.withColor(ChatFormatting.GRAY).withItalic(false)),
            Component.literal("(with no one to bring back: one more life for you)").withStyle(st -> st.withColor(ChatFormatting.DARK_GRAY).withItalic(false)))));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return carpetf.spectate.ItemHooks.tagged(stack, BEACON_TAG, "1");
    }

    static boolean isBeacon(ItemStack stack) {
        return !carpetf.spectate.ItemHooks.tag(stack, BEACON_TAG).isEmpty();
    }

    /** The right-click hook. */
    public static boolean useBeacon(ServerPlayer player, ItemStack stack) {
        if (!isBeacon(stack)) return false;
        if (current == null || current.phase != Phase.FIGHTING || !current.inMatch(player)) {
            player.sendSystemMessage(Component.literal("The revive beacon only works in a Rift Royale fight.").withStyle(ChatFormatting.GRAY), true);
            return true;
        }
        current.revive(player);
        stack.shrink(1);
        return true;
    }

    /** Brings back every teammate who is out; with nobody to bring back, one more life instead. */
    private void revive(ServerPlayer user) {
        String self = Duel.name(user);
        Integer team = teamOf.get(self);
        List<String> back = new ArrayList<>();
        if (team != null) {
            for (UUID id : new ArrayList<>(eliminated)) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p == null || !team.equals(teamOf.get(Duel.name(p)))) continue;
                eliminated.remove(id);
                carpetf.spectate.Ghosts.release(p);
                p.setGameMode(GameType.SURVIVAL);
                carpetf.zone.Zones.assign(p, zone);
                lives.put(Duel.name(p), 1);
                respawn(p, user.position());
                back.add(Duel.name(p));
            }
            BotManager manager = BotManager.get();
            for (Map.Entry<String, Integer> e : new ArrayList<>(outBots.entrySet())) {
                if (!team.equals(e.getValue())) continue;
                String name = e.getKey();
                BotSettings bs = botSettings.getOrDefault(name, BotSettings.defaults().withKit(startKit).withTier(Tier.T3));
                if (manager.player(name) != null) manager.remove(name);
                if (manager.spawn(name, bs.withMode(BotMode.FFA).withRespawn(false), new SpawnPoint(level, user.position(), 0, 0)).isPresent()) continue;
                outBots.remove(name);
                FakePlayer bot = manager.player(name);
                if (bot == null) continue;
                carpetf.zone.Zones.assign(bot, zone);
                lives.put(name, 1);
                respawn(bot, user.position());
                back.add(name);
            }
            teamPlace.remove(team);
        }
        Vec3 at = user.position();
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, at.x, at.y + 1, at.z, 120, 0.8, 1.2, 0.8, 0.6);
        if (back.isEmpty()) {
            int left = lives.merge(self, 1, Integer::sum);
            broadcast(Component.literal("✦ " + self + " used a Revive Beacon: one more life (" + left + ")").withStyle(ChatFormatting.AQUA));
        } else {
            broadcast(Component.literal("✦ " + self + " used a Revive Beacon: " + String.join(", ", back) + " "
                + (back.size() == 1 ? "is" : "are") + " back!").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        }
    }

    /** A bot carrying the beacon uses it as soon as a teammate is out (checked every two seconds). */
    private void useBeaconIfUseful(FakePlayer bot) {
        if ((ticks + bot.getId()) % 40 != 0) return;
        var inv = bot.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!isBeacon(stack)) continue;
            Integer team = teamOf.get(Duel.name(bot));
            boolean mateOut = team != null && (outBots.containsValue(team) || eliminated.stream()
                .map(id -> server.getPlayerList().getPlayer(id)).anyMatch(p -> p != null && team.equals(teamOf.get(Duel.name(p)))));
            if (mateOut || lives.getOrDefault(Duel.name(bot), 1) == 1) {
                revive(bot);
                stack.shrink(1);
            }
            return;
        }
    }

    // --- who's still in ---

    private boolean fighting(ServerPlayer player) {
        return phase != Phase.OVER && joined.contains(player.getUUID()) && !eliminated.contains(player.getUUID())
            && teamOf.containsKey(Duel.name(player));
    }

    private boolean inMatch(ServerPlayer p) {
        if (p instanceof FakePlayer) {
            return bots.contains(Duel.name(p));
        }
        return fighting(p);
    }

    private boolean alive(String name) {
        if (bots.contains(name)) {
            FakePlayer bot = BotManager.get().player(name);
            return bot != null && bot.isAlive();
        }
        ServerPlayer player = server.getPlayerList().getPlayerByName(name);
        return player != null && fighting(player);
    }

    private Set<Integer> aliveTeams() {
        Set<Integer> teams = new HashSet<>();
        teamOf.forEach((name, team) -> {
            if (alive(name)) {
                teams.add(team);
            }
        });
        return teams;
    }

    private long aliveCount() {
        return teamOf.keySet().stream().filter(this::alive).count();
    }

    private List<ServerPlayer> participants() {
        return joined.stream().map(id -> server.getPlayerList().getPlayer(id)).filter(Objects::nonNull).toList();
    }

    // --- messages ---

    private void broadcast(Component message) {
        server.getPlayerList().broadcastSystemMessage(message, false);
    }

    private void titleAll(Component title, Component subtitle) {
        for (ServerPlayer player : participants()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 25, 8));
            player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
            player.connection.send(new ClientboundSetTitleTextPacket(title));
        }
    }

    private void actionBarAll(Component message) {
        for (ServerPlayer player : participants()) {
            player.sendSystemMessage(message, true);
        }
    }

    /** For tests and logs: the state of the running match. */
    public static Map<String, Object> testInfo() {
        Map<String, Object> out = new LinkedHashMap<>();
        if (current == null) return out;
        Royale r = current;
        out.put("phase", r.phase.name());
        out.put("level", r.level.dimension().identifier().toString());
        out.put("centre", r.arena.centre);
        out.put("design", r.arena.designTitle());
        out.put("centreChests", r.arena.centreChests.size());
        out.put("outerChests", r.arena.outerChests.size());
        out.put("fighters", r.teamOf.size());
        out.put("aliveTeams", r.phase == Phase.FIGHTING ? r.aliveTeams().size() : -1);
        out.put("lives", new HashMap<>(r.lives));
        out.put("falling", new HashSet<>(r.falling));
        out.put("eliminated", r.eliminated.size());
        out.put("teamSizes", new HashMap<>(r.teamSizes));
        if (r.map != null) {
            out.put("chestsPlanned", r.map.chestsPlanned());
            out.put("chestsPlaced", r.map.placedCount());
            out.put("pois", r.map.pois.size());
            out.put("poisBuilt", r.map.pois.stream().filter(p -> p.built).count());
            out.put("guardians", r.map.guardianNames().size());
            out.put("poiCentres", r.map.pois.stream().map(p -> new BlockPos(p.x, 0, p.z)).toList());
        }
        if (r.zone != null) out.put("borderHalf", r.zone.borderHalf());
        return out;
    }

    /** For the menu. */
    public static String status() {
        return current == null ? "Not running" : String.format(Locale.ROOT, "Running: %d %s, %s",
            current.settings.teams(), current.settings.teamSize() == 1 ? "solos" : "teams of " + current.settings.teamSize(),
            current.phase.name().toLowerCase(Locale.ROOT));
    }
}
