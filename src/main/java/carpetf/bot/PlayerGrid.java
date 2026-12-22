package carpetf.bot;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.core.component.DataComponents;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Per-tick 16x16-block spatial grid of players in a {@link ServerLevel} for exact, lossless neighborhood
 * and nearest-enemy queries in {@link BotBrain} when 32+ players are active in the same level. The game's own searches
 * for the nearest player go through it too (see NearestPlayerMixin): mobs despawning, picking a target or
 * spawning each asked every bot in the world.
 *
 * <p>Real (non-bot) players are kept in a tiny {@link #humans} list scanned unconditionally on every query;
 * {@link FakePlayer} positions are synchronized the moment they change (see BotMoveMixin). Rebuilt lazily at most once
 * per tick (and when players come or go), and cleared on {@link BotManager#stop()} so no {@link ServerLevel} reference
 * is ever retained.
 */
public final class PlayerGrid extends CellGrid<ServerPlayer> {
    static final int MIN_PLAYERS = 32;

    private static final PlayerGrid INSTANCE = new PlayerGrid();

    private @Nullable ServerLevel level;
    private long gameTime = Long.MIN_VALUE;
    private int playerCount = -1;
    private @Nullable ServerPlayer lastPlayer;
    private int generation;
    /** Someone wears something that makes mobs see them from further away than the mob's range (no vanilla item does). */
    private boolean conspicuous;
    private final ArrayList<ServerPlayer> humans = new ArrayList<>(8);

    private PlayerGrid() {}

    @Override protected double x(ServerPlayer p) { return p.getX(); }
    @Override protected double y(ServerPlayer p) { return p.getY(); }
    @Override protected double z(ServerPlayer p) { return p.getZ(); }

    @Override
    protected int order(ServerPlayer p) {
        return orderOf(p, level.players());
    }

    static @Nullable PlayerGrid forLevel(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        int count = players.size();
        if (count < MIN_PLAYERS) {
            return null;
        }
        // Players join at the end of the list: one leaving and another joining within a tick shows in the last one.
        if (INSTANCE.level != level || INSTANCE.gameTime != level.getGameTime() || INSTANCE.playerCount != count
            || INSTANCE.lastPlayer != players.get(count - 1)) {
            INSTANCE.rebuild(level, players);
        }
        return INSTANCE;
    }

    /** A bot's position changed. */
    public static void syncBotPosition(FakePlayer bot) {
        if (bot.gridGen != INSTANCE.generation || INSTANCE.level != bot.level()) {
            return;
        }
        int cx = cellOf(bot.getX()), cz = cellOf(bot.getZ());
        if (cx == bot.gridCx && cz == bot.gridCz) {
            return;
        }
        INSTANCE.move(bot, bot.gridCx, bot.gridCz, cx, cz);
        bot.gridCx = cx;
        bot.gridCz = cz;
    }

    static void clear() {
        INSTANCE.reset();
        INSTANCE.humans.clear();
        INSTANCE.level = null;
        INSTANCE.lastPlayer = null;
        INSTANCE.gameTime = Long.MIN_VALUE;
        INSTANCE.playerCount = -1;
        INSTANCE.generation++;
    }

    private void rebuild(ServerLevel level, List<ServerPlayer> players) {
        reset();
        humans.clear();
        this.level = level;
        this.gameTime = level.getGameTime();
        this.playerCount = players.size();
        this.lastPlayer = players.get(playerCount - 1);
        this.conspicuous = false;
        int gen = ++this.generation;
        for (int i = 0, n = playerCount; i < n; i++) {
            ServerPlayer p = players.get(i);
            conspicuous = conspicuous || conspicuous(p);
            if (p instanceof FakePlayer bot) {
                bot.gridGen = gen;
                bot.gridOrder = i;
                bot.gridCx = cellOf(bot.getX());
                bot.gridCz = cellOf(bot.getZ());
                add(bot.gridCx, bot.gridCz, bot);
            } else {
                humans.add(p);
            }
        }
    }

    private static boolean conspicuous(ServerPlayer p) {
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            var visibility = p.getItemBySlot(slot).get(DataComponents.MOB_VISIBILITY);
            if (visibility != null && visibility.visibility() > 1) return true;
        }
        return false;
    }

    ArrayList<ServerPlayer> humans() {
        return humans;
    }

    static int orderOf(ServerPlayer p, List<ServerPlayer> allPlayers) {
        if (p instanceof FakePlayer bot && bot.gridGen == INSTANCE.generation) {
            return bot.gridOrder;
        }
        return allPlayers.indexOf(p);
    }

    // --- the game's own searches ---

    /** Whether the methods below can answer for this level; if not, the game's own loop does. */
    public static boolean covers(ServerLevel level) {
        return level.players().size() >= MIN_PLAYERS && level.getServer().isSameThread() && BotManager.running();
    }

    /** EntityGetter.getNearestPlayer: the nearest player passing {@code test}, closer than {@code range} unless negative. */
    public static @Nullable ServerPlayer nearest(ServerLevel level, double x, double y, double z, double range,
                                                 @Nullable Predicate<? super ServerPlayer> test) {
        PlayerGrid grid = forLevel(level);
        ServerPlayer human = null;
        double best = -1.0;
        ArrayList<ServerPlayer> humans = grid.humans;
        for (int i = 0, n = humans.size(); i < n; i++) {
            ServerPlayer p = humans.get(i);
            if (test != null && !test.test(p)) continue;
            double distance = p.distanceToSqr(x, y, z);
            if ((range < 0.0 || distance < range * range) && (best == -1.0 || distance < best)) {
                best = distance;
                human = p;
            }
        }
        return grid.nearest(x, y, z, range, test, human);
    }

    /**
     * ServerEntityGetter.getNearestPlayer with conditions. Most of these come from mobs that can only see a few blocks,
     * so this looks at the bots near the mob instead of asking each bot about its team, armour and so on.
     *
     * @param sight how far {@code source} can see at most (TargetingConditions' range, at least 2), or negative if
     *              the conditions have no limit
     */
    public static @Nullable ServerPlayer nearest(ServerLevel level, TargetingConditions conditions, @Nullable LivingEntity source,
                                                 double x, double y, double z, double sight) {
        Predicate<ServerPlayer> test = p -> conditions.test(level, source, p);
        PlayerGrid grid = forLevel(level);
        // Sight is measured from the mob, "nearest" from (x, y, z): usually its eyes, straight above.
        if (source == null || sight < 0 || grid.conspicuous || source.getX() != x || source.getZ() != z) {
            return nearest(level, x, y, z, -1, test);
        }
        ServerPlayer best = null;
        double bestSq = 0;
        List<ServerPlayer> all = level.players();
        ArrayList<ServerPlayer> humans = grid.humans;
        for (int i = 0, n = humans.size(); i < n; i++) {
            ServerPlayer p = humans.get(i);
            double distance = p.distanceToSqr(x, y, z);
            if ((best == null || distance < bestSq) && test.test(p)) {
                best = p;
                bestSq = distance;
            }
        }
        int fromX = cellOf(x - sight), toX = cellOf(x + sight), fromZ = cellOf(z - sight), toZ = cellOf(z + sight);
        if ((long) (toX - fromX + 1) * (toZ - fromZ + 1) > 1024) return nearest(level, x, y, z, -1, test);
        for (int cx = Math.max(fromX, grid.minCx()), endX = Math.min(toX, grid.maxCx()); cx <= endX; cx++) {
            for (int cz = Math.max(fromZ, grid.minCz()), endZ = Math.min(toZ, grid.maxCz()); cz <= endZ; cz++) {
                ArrayList<ServerPlayer> cell = grid.cell(cx, cz);
                if (cell == null) continue;
                for (int i = 0, n = cell.size(); i < n; i++) {
                    ServerPlayer p = cell.get(i);
                    if (source.distanceToSqr(p.getX(), p.getY(), p.getZ()) > sight * sight) continue;
                    double distance = p.distanceToSqr(x, y, z);
                    boolean better = best == null || distance < bestSq
                        || (distance == bestSq && ((FakePlayer) p).gridOrder < orderOf(best, all));
                    if (better && test.test(p)) {
                        best = p;
                        bestSq = distance;
                    }
                }
            }
        }
        return best;
    }
}
