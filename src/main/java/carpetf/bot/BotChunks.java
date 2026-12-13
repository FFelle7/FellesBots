package carpetf.bot;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Chunk loading for Rift Royale bots (1.1.8 fix for "chunks load SO slowly"). In 26.3 every player, bots included, loads
 * a square of the world's full view distance (10: 441 chunks); 300 bots spread over a fresh map asked for tens of
 * thousands of new chunks at once and a real player's chunks waited behind them. Royale bots are now left out of
 * vanilla's player tickets (the ChunkMap.skipPlayer mixin) and carry one small ticket of their own instead: radius 3,
 * so 7x7 chunks are loaded round a bot and the 3x3 in the middle simulate (arrows and pearls fly there).
 */
public final class BotChunks {
    /** Loaded radius round a Royale bot; RADIUS - 1 of it simulates. */
    static final int RADIUS = 3;
    private static TicketType ticket;

    private record Held(ServerLevel level, ChunkPos pos) {
    }

    private static final Map<UUID, Held> HELD = new HashMap<>();

    private BotChunks() {
    }

    public static void registerTicket() {
        ticket = Registry.register(BuiltInRegistries.TICKET_TYPE, "carpetf:bot",
            new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION
                | TicketType.FLAG_KEEP_DIMENSION_ACTIVE));
    }

    /** Whether this player loads chunks through its own small ticket instead of vanilla's player ticket. */
    public static boolean light(ServerPlayer p) {
        return p instanceof FakePlayer bot && Royale.isInRoyale(bot);
    }

    /** Every tick: each light bot's ticket follows it; tickets of bots that are gone (or no longer light) go. */
    public static void tick(MinecraftServer server) {
        if (ticket == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!(p instanceof FakePlayer) || !light(p)) continue;
            ServerLevel level = p.level();
            ChunkPos now = p.chunkPosition();
            Held held = HELD.get(p.getUUID());
            if (held != null && held.level == level && held.pos.equals(now)) continue;
            level.getChunkSource().addTicketWithRadius(ticket, now, RADIUS);
            if (held != null) held.level.getChunkSource().removeTicketWithRadius(ticket, held.pos, RADIUS);
            HELD.put(p.getUUID(), new Held(level, now));
        }
        if (server.getTickCount() % 20 != 0 || HELD.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Held>> it = HELD.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Held> e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || p.isRemoved() || !light(p)) {
                e.getValue().level.getChunkSource().removeTicketWithRadius(ticket, e.getValue().pos, RADIUS);
                it.remove();
            }
        }
    }

    public static int held() {
        return HELD.size();
    }

    public static void clear() {
        for (Held h : HELD.values()) h.level.getChunkSource().removeTicketWithRadius(ticket, h.pos, RADIUS);
        HELD.clear();
    }
}
