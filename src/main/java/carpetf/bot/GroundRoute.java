package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.PriorityQueue;

/** Short ground routes around obstacles, shared by combat pursuit and walking to a point. */
final class GroundRoute {
    private record Node(BlockPos pos, Node parent, int steps, double remaining) {}
    private static final int SEARCH_LIMIT = 240;
    private final FakePlayer bot;
    private final ArrayDeque<BlockPos> path = new ArrayDeque<>();
    private BlockPos destination;
    private int retryAt;
    private int waypointSince;
    private static long budgetTick = Long.MIN_VALUE;
    private static int searches;

    GroundRoute(FakePlayer bot) { this.bot = bot; }

    boolean steer(Vec3 goal, boolean stuck) {
        BlockPos end = BlockPos.containing(goal);
        if (destination != null && destination.distSqr(end) > 16) path.clear();
        if (!path.isEmpty() && (bot.tickCount - waypointSince > 26 || !clear(path.peekFirst()))) path.clear();
        while (!path.isEmpty()) {
            Vec3 point = Vec3.atBottomCenterOf(path.peekFirst());
            Vec3 offset = point.subtract(bot.position());
            if (offset.horizontalDistance() > 2.8 || Math.abs(offset.y) > 2.5) {
                path.clear();
                break;
            }
            if (offset.horizontalDistance() > 0.28 || Math.abs(offset.y) > 0.65) {
                double yaw = Math.toRadians(bot.getYRot());
                double scale = 1 / Math.max(0.45, offset.horizontalDistance());
                bot.zza = (float)((offset.z * Math.cos(yaw) - offset.x * Math.sin(yaw)) * scale);
                bot.xxa = (float)((offset.x * Math.cos(yaw) + offset.z * Math.sin(yaw)) * scale);
                bot.setSprinting(false);
                bot.setJumping(offset.y > 0.45 && bot.onGround());
                return true;
            }
            path.removeFirst();
            waypointSince = bot.tickCount;
        }
        if (!stuck || !bot.onGround() || bot.tickCount < retryAt) return false;
        long tick = bot.level().getGameTime();
        if (tick != budgetTick) { budgetTick = tick; searches = 0; }
        if (searches >= 4) return false;
        searches++;
        retryAt = bot.tickCount + 15 + Math.floorMod(bot.getId(), 10);
        destination = end;
        waypointSince = bot.tickCount;
        search(bot.blockPosition(), end);
        return !path.isEmpty() && steer(goal, false);
    }

    private void search(BlockPos start, BlockPos end) {
        var frontier = new PriorityQueue<Node>(Comparator.comparingDouble(n -> n.steps + n.remaining));
        var costs = new HashMap<BlockPos, Integer>();
        Node origin = new Node(start, null, 0, distance(start, end));
        Node best = origin;
        frontier.add(origin);
        // The border it collides with: its zone's (an arena, the spawn) or the world's.
        var border = carpetf.zone.Zones.borderFor(bot, bot.level(), bot.level().getWorldBorder());
        costs.put(start, 0);
        for (int i = 0; i < SEARCH_LIMIT && !frontier.isEmpty(); i++) {
            Node current = frontier.remove();
            if (current.steps != costs.get(current.pos)) continue;
            if (current.remaining < best.remaining) best = current;
            if (current.pos.equals(end)) break;
            if (current.steps >= 24) continue;
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos next = current.pos.relative(dir);
                if (bot.level().getChunkSource().getChunkNow(next.getX() >> 4, next.getZ() >> 4) == null || !border.isWithinBounds(next)) continue;
                if (!clear(next)) {
                    if (!clear(current.pos.above()) || !clear(next.above())) continue;
                    next = next.above();
                } else if (!floor(next)) {
                    next = next.below();
                    if (!clear(next)) continue;
                }
                if (!floor(next)) continue;
                int cost = current.steps + 1;
                if (cost >= costs.getOrDefault(next, Integer.MAX_VALUE)) continue;
                costs.put(next, cost);
                Node child = new Node(next, current, cost, distance(next, end));
                if (next.equals(end)) { best = child; frontier.clear(); break; }
                frontier.add(child);
            }
        }
        for (Node n = best; n.parent != null; n = n.parent) path.addFirst(n.pos);
    }

    private boolean clear(BlockPos feet) {
        ServerLevel level = bot.level();
        return !BotWorld.blocksMovement(level, feet) && !BotWorld.blocksMovement(level, feet.above())
            && !BotWorld.isDangerous(level, feet) && !BotWorld.isWeb(level, feet);
    }

    private boolean floor(BlockPos feet) {
        return BotWorld.solidTop(bot.level(), feet.below()) && !BotWorld.isDangerous(bot.level(), feet.below());
    }

    private static double distance(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) + 0.5 * Math.abs(a.getY() - b.getY());
    }
}
