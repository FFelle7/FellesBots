package carpetf.zone;

import carpetf.CarpetF;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Who is in which {@link Zone}, and the hooks (see the zone mixins) that keep them there. A player is in the zone they
 * were {@link #assign assigned} to, or else in the default zone (the spawn, set by the PvP mod) if there is one for
 * where they are. Their client gets the zone's border instead of the dimension's, and the server uses the same border
 * for their collisions, so walking, sprinting, elytra, riptide and vehicles all stop at it; whatever still gets
 * through (pearls landing outside, hacked clients, spectators) is put back by the clamp in {@link #tick}.
 */
public final class Zones {
    private static final Map<UUID, Zone> ASSIGNED = new HashMap<>();
    /** Zones that exist right now (for explosions, ticking borders), assigned or registered. */
    private static final Set<Zone> ZONES = new LinkedHashSet<>();
    /** Where each zoned player last stood inside their zone. */
    private static final Map<UUID, Vec3> LAST_INSIDE = new HashMap<>();
    private static final Function<ServerPlayer, @Nullable Zone> NO_ZONE = p -> null;
    private static Function<ServerPlayer, @Nullable Zone> fallback = NO_ZONE;

    public static boolean unrestricted() {
        return fallback == NO_ZONE && ASSIGNED.isEmpty() && ZONES.isEmpty();
    }
    private static int clamped;

    private Zones() {
    }

    // --- membership ---

    /** Makes a zone known (explosions in it are limited, its border ticks) without assigning anyone yet. */
    public static void register(Zone zone) {
        ZONES.add(zone);
    }

    /** The zone is gone: everyone in it is released (they see their level's border again). */
    public static void unregister(Zone zone) {
        ZONES.remove(zone);
        for (UUID id : List.copyOf(ASSIGNED.keySet())) {
            if (ASSIGNED.get(id) == zone) {
                ASSIGNED.remove(id);
                LAST_INSIDE.remove(id);
                ServerPlayer p = zone.level().getServer().getPlayerList().getPlayer(id);
                if (p != null) sendBorder(p);
            }
        }
    }

    /** The zone players are in when nobody assigned them one (the spawn). May return null. */
    public static void setDefault(Function<ServerPlayer, @Nullable Zone> resolver) {
        fallback = resolver == null ? NO_ZONE : resolver;
    }

    /** Puts a player (or bot) in a zone; they see its border from now on. Teleport them into it right after. */
    public static void assign(ServerPlayer player, Zone zone) {
        ZONES.add(zone);
        ASSIGNED.put(player.getUUID(), zone);
        LAST_INSIDE.remove(player.getUUID());
        sendBorder(player);
    }

    /** Takes a player out of their assigned zone (they fall back to the default zone, if any, or none). */
    public static void release(ServerPlayer player) {
        if (ASSIGNED.remove(player.getUUID()) != null) {
            LAST_INSIDE.remove(player.getUUID());
            sendBorder(player);
        }
    }

    /** The zone this entity is held in, or null. Vehicles follow whoever controls them. */
    public static @Nullable Zone of(@Nullable Entity entity) {
        if (entity == null) return null;
        if (!(entity instanceof ServerPlayer player)) {
            if (entity.isVehicle() && entity.getControllingPassenger() instanceof ServerPlayer driver) {
                return of(driver);
            }
            return null;
        }
        Zone zone = ASSIGNED.get(player.getUUID());
        if (zone == null) zone = fallback.apply(player);
        return zone != null && zone.level() == player.level() ? zone : null;
    }

    /** The zone this player is assigned to (not the default one), or null. */
    public static @Nullable Zone assigned(ServerPlayer player) {
        return ASSIGNED.get(player.getUUID());
    }

    public static List<Zone> all() {
        return List.copyOf(ZONES);
    }

    // --- borders ---

    /** The border this entity collides with in {@code level}: its zone's, or the level's own. */
    public static WorldBorder borderFor(@Nullable Entity entity, Level level, WorldBorder levelBorder) {
        if (entity == null || level.isClientSide()) return levelBorder;
        Zone zone = of(entity);
        return zone != null && zone.level() == level ? zone.border() : levelBorder;
    }

    /** The border a player should see in {@code level} (used whenever the server sends them a level's info). */
    public static WorldBorder borderToSend(ServerPlayer player, ServerLevel level) {
        Zone zone = ASSIGNED.get(player.getUUID());
        if (zone == null || zone.level() != level) {
            zone = fallback.apply(player);
            if (zone != null && zone.level() != level) zone = null;
        }
        return zone != null ? zone.border() : level.getWorldBorder();
    }

    static void sendBorder(ServerPlayer player) {
        if (player.connection == null) return;
        player.connection.send(new ClientboundInitializeBorderPacket(borderToSend(player, player.level())));
    }

    /** A zone's border changed (a storm started shrinking): everyone in it gets the new one. */
    static void resend(Zone zone) {
        MinecraftServer server = zone.level().getServer();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (of(p) == zone) sendBorder(p);
        }
    }

    // --- rules (called by the mixins) ---

    /** Whether this entity may place or break a block at {@code pos}. Entities outside any zone always may. */
    public static boolean mayBuild(@Nullable Entity entity, BlockPos pos) {
        Zone zone = of(entity);
        return zone == null || zone.level() != entity.level() || zone.mayBuild(pos);
    }

    /** The zone a point (an explosion) is in: a registered or assigned zone, else the default zone there, or null. */
    public static @Nullable Zone zoneAt(ServerLevel level, Vec3 center) {
        for (Zone zone : ZONES) {
            if (zone.level() == level && zone.contains(center)) return zone;
        }
        return null;
    }

    /** Whether this player is held in a zone (so can't use portals or spectator teleports out of it). */
    public static boolean held(@Nullable Entity entity) {
        return of(entity) != null;
    }

    /**
     * Whether {@code entity} can get to a point: always outside zones, else only inside its zone's border (with
     * {@code inset} to spare). Bots use it so they never chase someone they can't reach past their border.
     */
    public static boolean canReach(@Nullable Entity entity, Vec3 pos, double inset) {
        Zone zone = of(entity);
        return zone == null || zone.isStorm() || zone.level() != entity.level() || zone.insideBorder(pos.x, pos.z, inset);
    }

    /** Whether a point is inside the zone of the entity that owns it (an ender pearl's thrower). */
    public static boolean insideOwnersZone(@Nullable Entity owner, Level level, Vec3 pos, double inset) {
        Zone zone = of(owner);
        return zone == null || zone.level() != level || zone.contains(pos.x, pos.z, inset);
    }

    // --- ticking ---

    /** Every server tick: borders move, and anyone outside their zone is put back. */
    public static void tick(MinecraftServer server) {
        for (Zone zone : ZONES) zone.border().tick();
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            Zone zone = of(p);
            if (zone == null || p.isRemoved()) {
                LAST_INSIDE.remove(p.getUUID());
                continue;
            }
            if (p.getY() < zone.minY()) {
                LAST_INSIDE.remove(p.getUUID());
                if (zone.escapeHandler() != null) zone.escapeHandler().accept(p);
                else putBack(p, zone);
                continue;
            }
            if (zone.insideWall(p.getX(), p.getZ(), 0.25)) {
                LAST_INSIDE.put(p.getUUID(), p.position());
                continue;
            }
            putBack(p, zone);
        }
    }

    /** How many times someone was put back inside their zone (for tests). */
    public static int clampCount() {
        return clamped;
    }

    private static void putBack(ServerPlayer p, Zone zone) {
        clamped++;
        p.stopRiding();
        Vec3 back = LAST_INSIDE.get(p.getUUID());
        if (back == null || !zone.insideWall(back.x, back.z, 0.25)) {
            double inset = Math.min(2, zone.half() / 2);
            Vec3 c = zone.center();
            double x = c.x + Mth.clamp(p.getX() - c.x, -zone.half() + inset, zone.half() - inset);
            double z = c.z + Mth.clamp(p.getZ() - c.z, -zone.half() + inset, zone.half() - inset);
            ServerLevel level = zone.level();
            int bx = Mth.floor(x), bz = Mth.floor(z);
            level.getChunk(bx >> 4, bz >> 4);
            double y = Math.max(p.getY(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz));
            back = new Vec3(x, y, z);
        }
        p.teleportTo(zone.level(), back.x, back.y, back.z, Set.of(), p.getYRot(), p.getXRot(), true);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
        if (clamped % 200 == 1) CarpetF.LOGGER.debug("Put {} back inside {}", p.getGameProfile().name(), zone);
    }

    /** Server stopping: forget everything. */
    public static void clear() {
        ASSIGNED.clear();
        ZONES.clear();
        LAST_INSIDE.clear();
        fallback = NO_ZONE;
    }

    /** TEST ONLY: who is assigned where. */
    public static Map<UUID, Zone> assignments() {
        return new HashMap<>(ASSIGNED);
    }

    static List<ServerPlayer> members(Zone zone) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : zone.level().getServer().getPlayerList().getPlayers()) {
            if (of(p) == zone) out.add(p);
        }
        return out;
    }
}
