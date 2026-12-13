package carpetf.bot;

import carpetf.zone.Zone;
import carpetf.zone.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What a bot does with nobody to fight: it walks about looking for someone, one random leg after another, mostly keeping
 * its direction. Targets are noticed while it walks, as always (see {@link BotBrain}), and Rift Royale sends it to chests
 * it comes near. In an arena or a Royale it roams the whole safe area; anywhere else it stays around the place where it
 * ran out of things to do, inside its zone. It never digs while roaming.
 *
 * <p>{@link #travel} is for walking to a far place. When a bot gets nowhere for a while (a cliff edge, a steep bank, a
 * pillar), it goes round in a random direction first, then accepts a longer drop, then mines its way down.
 */
final class Roam {
    /** Outside arenas and Royales a bot stays this close to where it started. */
    private static final double LEASH = 40;
    /** Getting less far than this in {@link #STUCK_AFTER} ticks counts as stuck. */
    private static final double PROGRESS = 5;
    private static final int STUCK_AFTER = 80;
    /** The same while mining, which takes a while without a pickaxe. */
    private static final int STUCK_DIGGING = 400;
    /** Walls are walked round first; only after this many tries it digs through. */
    private static final int WALL_AFTER = 3;
    /** Stuck this many times in one place: accept a fall that hurts, and later dig down. */
    private static final int LEAP_AFTER = 2;
    private static final int DIG_AFTER = 5;

    /** A square it may walk in. @param drift how often a leg leads toward the middle */
    record Area(double x, double z, double half, double drift) {
        boolean contains(double px, double pz) {
            return Math.abs(px - x) <= half && Math.abs(pz - z) <= half;
        }
    }

    private final BotBrain brain;
    private final FakePlayer bot;
    private final RandomSource random;
    private @Nullable Vec3 home;
    private @Nullable Vec3 goal;
    private int goalUntil;
    private int pauseUntil;
    private double heading;
    /** Where it was when it last got somewhere, and when. */
    private @Nullable Vec3 mark;
    private int markAt;
    private int lastUsed = -1000;
    /** For {@link #travel}: how often it got stuck around one place, and the way round it is trying. */
    private int stuck;
    private @Nullable Vec3 stuckAt;
    private @Nullable Vec3 detour;
    private int detourUntil;

    Roam(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
        this.random = brain.random;
        this.heading = random.nextDouble() * Math.PI * 2;
    }

    @Override
    public String toString() {
        return "goal " + (goal == null ? "-" : BlockPos.containing(goal).toShortString()) + " detour " + (detour == null ? "-" : BlockPos.containing(detour).toShortString()) + " stuck " + stuck;
    }

    /** It found someone: the next time it has nothing to do, it starts from there. */
    void forget() {
        home = null;
        goal = null;
    }

    /** Bots of a duel, a trainer or another mode with sides wait for their opponent; a named target is all they care for. */
    private boolean mayRoam() {
        BotSettings settings = bot.settings();
        return settings.target() == null && (settings.mode() == BotMode.FFA || Modes.of(bot) == null);
    }

    /** One tick of wandering. @return true if it used the tick */
    boolean tick(@Nullable BotArena arena) {
        if (!mayRoam() || bot.isPassenger()) return false;
        Area royale = Royale.roamArea(bot);
        boolean leashed = arena == null && royale == null;
        if (home == null) home = bot.position();
        Area area = royale != null ? royale : arena != null ? new Area(arena.center().x, arena.center().z, arena.movementHalfWidth() - 5, 0.2) : around();
        if (area.half() < 6) return false;
        if (bot.tickCount < pauseUntil) {
            aimAround();
            return true;
        }
        boolean there = goal != null && flat(goal) < 2.5;
        if (goal == null || there || bot.tickCount > goalUntil || !moving() || !area.contains(goal.x, goal.z)) {
            if (goal != null && !there && !moving()) heading += Math.PI * (0.5 + random.nextDouble());
            // Between two walks people stop for a moment and look around; in a Royale they keep going.
            boolean rest = there && leashed && random.nextFloat() < 0.5f;
            goal = pick(area, royale != null ? 35 : leashed ? 10 : 8, royale != null ? 90 : leashed ? 30 : Math.max(12, area.half()));
            mark = null;
            if (goal == null || rest) {
                pauseUntil = bot.tickCount + (rest ? 20 + random.nextInt(60) : 15);
                return true;
            }
            goalUntil = bot.tickCount + 100 + (int) (flat(goal) * 8);
        }
        brain.walkTo(goal, false);
        return true;
    }

    /** Its surroundings outside arenas: near home, inside the zone it is held in. */
    private Area around() {
        Vec3 from = home;
        Zone zone = Zones.of(bot);
        if (zone == null) return new Area(from.x, from.z, LEASH, 0);
        double half = zone.borderHalf() - 6, x = zone.center().x, z = zone.center().z;
        double west = Math.max(from.x - LEASH, x - half), east = Math.min(from.x + LEASH, x + half);
        double north = Math.max(from.z - LEASH, z - half), south = Math.min(from.z + LEASH, z + half);
        return new Area((west + east) / 2, (north + south) / 2, Math.min(east - west, south - north) / 2, 0);
    }

    private void aimAround() {
        if (bot.tickCount % 25 == 0) heading += (random.nextDouble() - 0.5) * 2.4;
        brain.aim.turnTo((float) Math.toDegrees(Math.atan2(-Math.cos(heading), Math.sin(heading))), 0, bot.skill());
    }

    private double flat(Vec3 spot) {
        return spot.subtract(bot.position()).horizontalDistance();
    }

    /** Whether it got somewhere lately. Starts over after it did something else in between. */
    private boolean moving() {
        Vec3 now = bot.position();
        if (mark == null || bot.tickCount - lastUsed > 5 || mark.subtract(now).horizontalDistance() > PROGRESS) {
            mark = now;
            markAt = bot.tickCount;
        }
        lastUsed = bot.tickCount;
        return bot.tickCount - markAt < (brain.digging() ? STUCK_DIGGING : STUCK_AFTER);
    }

    /** A random spot it can stand on, mostly ahead, or null. Only looks at loaded chunks. */
    private @Nullable Vec3 pick(Area area, double min, double max) {
        boolean inward = random.nextFloat() < area.drift();
        double toMiddle = Math.atan2(area.z() - bot.getZ(), area.x() - bot.getX());
        for (int i = 0; i < 10; i++) {
            double angle = (inward ? toMiddle : heading) + random.nextGaussian() * (0.5 + i * 0.25);
            double distance = min + random.nextDouble() * (max - min) * (1 - i * 0.07);
            double x = bot.getX() + Math.cos(angle) * distance, z = bot.getZ() + Math.sin(angle) * distance;
            if (!area.contains(x, z)) continue;
            Vec3 spot = stand(x, z, distance);
            if (spot != null) {
                heading = angle;
                return spot;
            }
        }
        heading = toMiddle + random.nextGaussian();
        return null;
    }

    /** Ground to stand on at this column: near its own level (arenas with a roof), otherwise the surface. */
    private @Nullable Vec3 stand(double x, double z, double distance) {
        ServerLevel level = bot.level();
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null) return null;
        for (int y = bot.getBlockY() + 3; y >= bot.getBlockY() - 4; y--) {
            BlockPos feet = new BlockPos(bx, y, bz);
            if (standable(level, feet)) return Vec3.atBottomCenterOf(feet);
        }
        BlockPos feet = new BlockPos(bx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz), bz);
        return Math.abs(feet.getY() - bot.getY()) <= distance * 0.6 && standable(level, feet) ? Vec3.atBottomCenterOf(feet) : null;
    }

    private static boolean standable(ServerLevel level, BlockPos feet) {
        return BotWorld.solidTop(level, feet.below()) && !BotWorld.blocksMovement(level, feet) && !BotWorld.blocksMovement(level, feet.above())
            && level.getFluidState(feet).isEmpty() && !BotWorld.isDangerous(level, feet) && !BotWorld.isDangerous(level, feet.below());
    }

    /** Walks to a spot that may be far away, and finds a way on when it gets stuck. */
    void travel(Vec3 spot) {
        travel(spot, false);
    }

    /** @param urgent dig through a wall at once (the border is coming) */
    void travel(Vec3 spot, boolean urgent) {
        if (bot.tickCount - lastUsed > 200) detour = null;
        if (stuckAt != null && flat(stuckAt) > 30) {
            stuckAt = null;
            stuck = 0;
        }
        boolean moving = moving();
        if (detour != null && (bot.tickCount > detourUntil || flat(detour) < 2.5)) {
            detour = null;
            mark = null;
            moving = true;
        }
        if (!moving && flat(spot) > 4) {
            if (stuckAt == null) stuckAt = bot.position();
            stuck++;
            mark = null;
            if (stuck >= DIG_AFTER && bot.onGround() && brain.digDown()) {
                detour = null;
                return;
            }
            if (stuck >= LEAP_AFTER) brain.bold(160);
            Vec3 shore = shore(spot);
            detour = shore != null ? shore : around(spot);
            detourUntil = bot.tickCount + 160;
        }
        brain.walkTo(detour != null ? detour : spot, urgent || stuck >= WALL_AFTER);
    }

    /** Swimming against a bank too high to climb: the best shore nearby that is level with the water. Null on dry land. */
    private @Nullable Vec3 shore(Vec3 spot) {
        ServerLevel level = bot.level();
        BlockPos water = bot.blockPosition();
        for (int down = 0; down < 3 && level.getFluidState(water).isEmpty(); down++) water = water.below();
        if (level.getFluidState(water).isEmpty()) return null;
        while (!level.getFluidState(water.above()).isEmpty() && water.getY() < bot.getBlockY() + 12) water = water.above();
        Vec3 best = null;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 60; i++) {
            double angle = random.nextDouble() * Math.PI * 2, distance = 4 + random.nextDouble() * (20 + 6 * stuck);
            int x = (int) Math.floor(bot.getX() + Math.cos(angle) * distance), z = (int) Math.floor(bot.getZ() + Math.sin(angle) * distance);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
            BlockPos feet = new BlockPos(x, water.getY() + 1, z);
            if (!standable(level, feet)) continue;
            // Close by first; the way on counts too, less so each time it gets stuck here.
            double cost = distance + spot.subtract(Vec3.atBottomCenterOf(feet)).horizontalDistance() / (1 + stuck) + random.nextDouble() * 4 * stuck;
            if (cost < least) {
                least = cost;
                best = Vec3.atBottomCenterOf(feet);
            }
        }
        return best;
    }

    /** A way round: somewhere 12 to 40 blocks off, at first roughly toward the spot, then in any direction. */
    private @Nullable Vec3 around(Vec3 spot) {
        double toward = Math.atan2(spot.z - bot.getZ(), spot.x - bot.getX());
        double spread = Math.min(Math.PI, 0.9 + 0.5 * stuck);
        for (int i = 0; i < 12; i++) {
            double angle = toward + (random.nextBoolean() ? 1 : -1) * (0.5 + random.nextDouble() * (spread - 0.5));
            double distance = 12 + random.nextDouble() * 28;
            Vec3 at = stand(bot.getX() + Math.cos(angle) * distance, bot.getZ() + Math.sin(angle) * distance, distance * 2);
            if (at != null) return at;
        }
        return null;
    }
}
