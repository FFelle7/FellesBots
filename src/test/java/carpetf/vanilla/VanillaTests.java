package carpetf.vanilla;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * A separate test mod that knows nothing about F-Bots, so the same test also runs on plain Minecraft.
 *
 * <p>{@code CARPETF_VANILLA=ticks}: one ordinary survival player in a night world, no bots. Counts the mobs that appear,
 * disappear and pick the player as their target, prints one {@code VANILLA} line and stops the server.
 *
 * <p>{@code CARPETF_GUESTS=n}: adds players who join over the network and walk around to whatever test is
 * running, and says what they saw in one {@code GUESTS} line.
 */
public final class VanillaTests implements ModInitializer {
    private static final Random RANDOM = new Random(20261222);
    private final List<ServerPlayer> guests = new ArrayList<>();
    private final Map<Mob, String> known = new HashMap<>();
    private final Map<String, Integer> appeared = new java.util.TreeMap<>();
    private int ticks, seen, despawned, killed, hunting;
    private long total, nanos, start;
    private boolean ready;
    private final List<RealPlayer> real = new ArrayList<>();
    private double furthest;

    @Override
    public void onInitialize() {
        String length = System.getenv("CARPETF_VANILLA"), count = System.getenv("CARPETF_GUESTS");
        if (count != null) ServerTickEvents.END_SERVER_TICK.register(server -> guests(server, Integer.parseInt(count)));
        if (count != null) ServerLifecycleEvents.SERVER_STOPPING.register(this::report);
        if (length == null) return;
        ServerTickEvents.START_SERVER_TICK.register(server -> start = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(server -> watch(server, Integer.parseInt(length)));
    }

    private void guests(MinecraftServer server, int count) {
        if (server.getTickCount() < 60) return;
        while (real.size() < count) real.add(new RealPlayer("Guest" + real.size(), server.getPort(), server.registryAccess()));
        for (int i = 0; i < real.size(); i++) {
            ServerPlayer player = server.getPlayerList().getPlayerByName("Guest" + i);
            RealPlayer guest = real.get(i);
            double angle = server.getTickCount() / 60.0 + i;
            guest.tick(Math.cos(angle) * 0.15, Math.sin(angle) * 0.15);
            if (player == null || player.isDeadOrDying()) continue;
            player.setHealth(player.getMaxHealth());
            if (guest.at != null && server.getTickCount() % 20 == 0) furthest = Math.max(furthest, guest.at.distanceTo(player.position()));
        }
    }

    /** What the guests saw, when the server stops. */
    private void report(MinecraftServer server) {
        long lost = real.stream().filter(g -> g.lost != null).count();
        Map<String, Integer> all = new java.util.TreeMap<>();
        for (RealPlayer guest : real) guest.received.forEach((k, v) -> all.merge(k, v, Integer::sum));
        long online = java.util.stream.IntStream.range(0, real.size()).filter(i -> server.getPlayerList().getPlayerByName("Guest" + i) != null).count();
        int chunks = all.getOrDefault("handleLevelChunkWithLight", 0);
        int moved = all.getOrDefault("handleMoveEntity", 0) + all.getOrDefault("handleEntityPositionSync", 0);
        System.out.println("GUESTS " + (lost == 0 && online == real.size() && online > 0 && furthest < 2 && moved > 0 && chunks >= 100 * online ? "PASS" : "FAIL") + " joined=" + online + "/" + real.size() + " lost=" + lost
            + " furthest apart=" + String.format(Locale.ROOT, "%.2f", furthest) + " chunks=" + chunks
            + " deaths=" + all.getOrDefault("handlePlayerCombatKill", 0) + " appeared=" + all.getOrDefault("ClientboundAddEntityPacket", 0) + " moved=" + moved + " packets=" + all.values().stream().mapToInt(i -> i).sum());
        real.stream().filter(g -> g.lost != null).limit(3).forEach(g -> System.out.println("GUESTS lost: " + g.lost));
        real.stream().filter(g -> g.at == null).limit(3).forEach(g -> System.out.println("GUESTS stuck after " + g.received));
    }

    private void watch(MinecraftServer server, int length) {
        ServerLevel level = server.overworld();
        int now = server.getTickCount();
        if (now == 40) {
            run(server, "gamerule advance_time false");
            run(server, "gamerule advance_weather false");
            run(server, "time set midnight");
            run(server, "difficulty normal");
            guests.add(join(server, "Alone"));
            run(server, "item replace entity Alone armor.chest with diamond_chestplate[enchantments={protection:4}]");
            run(server, "item replace entity Alone armor.feet with diamond_boots[enchantments={feather_falling:4}]");
        }
        if (now < 60) return;
        if (!ready) {
            if (!loaded(level, guests.getFirst())) return;
            ready = true;
            // Out in the open, where mobs can reach the player.
            ServerPlayer p = guests.getFirst();
            p.setPos(p.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getBlockX(), p.getBlockZ()), p.getZ());
            run(server, "tick sprint " + (length + 100));
        }
        ServerPlayer player = guests.getFirst();
        player.setHealth(player.getMaxHealth());
        player.doTick();
        nanos += System.nanoTime() - start;
        ticks++;
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof Mob mob) || mob.isRemoved()) continue;
            total++;
            if (mob.getTarget() == player) hunting++;
            if (known.putIfAbsent(mob, mob.getType().getCategory().getName()) == null) {
                seen++;
                appeared.merge(mob.getType().getCategory().getName(), 1, Integer::sum);
            }
        }
        known.keySet().removeIf(mob -> {
            if (!mob.isRemoved()) return false;
            if (mob.getRemovalReason() == Entity.RemovalReason.DISCARDED) despawned++;
            else killed++;
            return true;
        });
        if (ticks < length) return;
        System.out.println(String.format(Locale.ROOT, "VANILLA fbots=%s ticks=%d appeared=%d %s despawned=%d killed=%d alive=%.1f hunting=%.2f tick=%.3fms players=%d",
            FabricLoader.getInstance().isModLoaded("carpetf"), ticks, seen, appeared, despawned, killed, (double) total / ticks, (double) hunting / ticks,
            nanos / 1e6 / ticks, level.players().size()) + " seen=" + player.canBeSeenAsEnemy() + " dark=" + level.isDarkOutside() + " at=" + player.blockPosition().toShortString());
        server.halt(false);
    }

    /** Whether everything around the player is loaded and moving; time runs faster than the world can be made. */
    private static boolean loaded(ServerLevel level, ServerPlayer player) {
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                if (!level.isPositionEntityTicking(player.blockPosition().offset(x * 16, 0, z * 16))) return false;
            }
        }
        return true;
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    /** An ordinary player: only the network behind it is missing. */
    private static ServerPlayer join(MinecraftServer server, String name) {
        ServerLevel level = server.overworld();
        GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name);
        ServerPlayer player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        Connection connection = new Silent();
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, new CommonListenerCookie(profile, 0, player.clientInformation(), false));
        player.setGameMode(GameType.SURVIVAL);
        // Until the client says it is ready, mobs leave the player alone.
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        return player;
    }

    private static final class Silent extends Connection {
        Silent() {
            super(PacketFlow.SERVERBOUND);
        }

        @Override
        public void send(Packet<?> packet) {
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener listener) {
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
        }
    }
}
