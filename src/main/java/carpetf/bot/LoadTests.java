package carpetf.bot;

import carpetf.CarpetF;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/**
 * TEST ONLY ({@code CARPETF_LOAD="bots,seconds[,radius[,arena|open]]"}): how long a server tick takes with this many
 * bots in one free-for-all. {@code arena} runs it as a {@link Mode} with a {@link BotArena}, like the client's bot FFA;
 * {@code open} leaves the bots loose in the world. Bots are spread over a square and respawn, so the number fighting
 * stays about the same. Prints one {@code LOADTEST} line and stops the server.
 */
public final class LoadTests {
    private static final int SPAWNS_PER_TICK = 4;
    /** Ticks between the last spawn and the first sample, so everyone has found a fight. */
    private static final int WARM_UP = 300;
    private static final Tier[] TIERS = {Tier.T5, Tier.T4, Tier.T3, Tier.T2, Tier.T1, Tier.T0};

    private static int bots;
    private static int seconds;
    private static int radius = 80;
    private static boolean inArena = true;
    private static int spawned;
    private static int since;
    private static long tickStart;
    private static long firstSample;
    private static int samples;
    private static long alive;
    private static long mobs;
    private static long allocatedBefore;
    private static long cpuBefore;
    private static long[] nanos = new long[4096];
    private static final Random RANDOM = new Random(20261222);

    private LoadTests() {
    }

    public static void install() {
        String spec = System.getenv("CARPETF_LOAD");
        if (spec == null || spec.isBlank()) return;
        String[] parts = spec.split(",");
        bots = Integer.parseInt(parts[0].trim());
        seconds = Integer.parseInt(parts[1].trim());
        if (parts.length > 2) radius = Integer.parseInt(parts[2].trim());
        if (parts.length > 3) inArena = !parts[3].trim().equals("open");
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            int blocks = Math.min(radius, 120);
            run(server, "forceload add " + -blocks + " " + -blocks + " " + (blocks - 1) + " " + (blocks - 1));
            run(server, "gamerule advance_time false");
            if (inArena) Modes.add(new Arena(server.overworld()));
        });
        ServerTickEvents.START_SERVER_TICK.register(server -> tickStart = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(LoadTests::tick);
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void tick(MinecraftServer server) {
        long now = System.nanoTime();
        if (server.getTickCount() < 100) return;
        if (spawned < bots) {
            for (int i = 0; i < SPAWNS_PER_TICK && spawned < bots; i++) spawn(server.overworld());
            return;
        }
        if (since++ < WARM_UP) return;
        if (firstSample == 0) {
            firstSample = now;
            allocatedBefore = allocated();
            cpuBefore = cpu();
            return;
        }
        if (samples == nanos.length) nanos = Arrays.copyOf(nanos, samples * 2);
        nanos[samples++] = now - tickStart;
        for (String name : BotManager.get().names()) if (BotManager.get().isAlive(name)) alive++;
        if (samples % 20 == 1) for (var entity : server.overworld().getAllEntities()) if (entity instanceof net.minecraft.world.entity.Mob) mobs++;
        if (now - firstSample < seconds * 1_000_000_000L) return;
        report((now - firstSample) / 1e9);
        spawned = Integer.MAX_VALUE;
        since = Integer.MIN_VALUE;
        server.halt(false);
    }

    private static void spawn(ServerLevel level) {
        double x = (RANDOM.nextDouble() * 2 - 1) * (radius - 4);
        double z = (RANDOM.nextDouble() * 2 - 1) * (radius - 4);
        BotSettings settings = BotSettings.defaults().withKit(KitRegistry.defaultKit())
            .withTier(TIERS[spawned % TIERS.length]).withMode(BotMode.FFA).withRespawn(true);
        spawned++;
        BotManager.get().spawn("Load" + spawned, settings, new SpawnPoint(level, ground(level, x, z), 0, 0))
            .ifPresent(error -> CarpetF.LOGGER.error("LOADTEST spawn failed: {}", error));
    }

    private static Vec3 ground(ServerLevel level, double x, double z) {
        level.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        return new Vec3(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)), z);
    }

    /** Bytes the server thread has created so far. */
    private static long allocated() {
        return ((com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }

    /** Processor time of the server thread: other programs on the computer change this much less than the clock. */
    private static long cpu() {
        return java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
    }

    private static void report(double wall) {
        double cpuPerTick = (cpu() - cpuBefore) / 1e6 / samples;
        double perTick = (allocated() - allocatedBefore) / (double) samples / (1 << 20);
        long[] sorted = Arrays.copyOf(nanos, samples);
        Arrays.sort(sorted);
        double sum = 0;
        int late = 0;
        for (long n : sorted) {
            sum += n;
            if (n > 50_000_000L) late++;
        }
        Runtime runtime = Runtime.getRuntime();
        CarpetF.LOGGER.info(String.format(Locale.ROOT, "LOADTEST bots=%d alive=%.0f mode=%s radius=%d ticks=%d wall=%.1fs tps=%.2f "
                + "avg=%.2fms cpu=%.2fms p50=%.2f p95=%.2f p99=%.2f max=%.2f over50ms=%.1f%% alloc=%.1fMB/tick mobs=%.0f heap=%dMB",
            bots, alive / (double) samples, inArena ? "arena" : "open", radius, samples, wall, samples / wall, sum / samples / 1e6, cpuPerTick,
            at(sorted, 0.5), at(sorted, 0.95), at(sorted, 0.99), at(sorted, 1), 100.0 * late / samples, perTick,
            mobs / Math.ceil(samples / 20.0),
            (runtime.totalMemory() - runtime.freeMemory()) >> 20));
    }

    private static double at(long[] sorted, double share) {
        return sorted[Math.min(sorted.length - 1, (int) (share * sorted.length))] / 1e6;
    }

    /** Everyone against everyone inside the square; deaths are real and the bots respawn at random spots. */
    private static final class Arena implements Mode, BotArena {
        private final ServerLevel level;

        Arena(ServerLevel level) {
            this.level = level;
        }

        @Override public String title() { return "Load test"; }
        @Override public boolean tick() { return true; }
        @Override public boolean involves(ServerPlayer player) { return player instanceof FakePlayer; }
        @Override public boolean ownsBot(String name) { return name.startsWith("Load"); }
        @Override public boolean allowDamage(ServerPlayer victim, @Nullable ServerPlayer attacker) { return true; }
        @Override public boolean knockout(ServerPlayer victim) { return false; }
        @Override public void hit(ServerPlayer attacker, ServerPlayer victim) { }
        @Override public boolean enemies(FakePlayer bot, ServerPlayer other) { return other != bot; }
        @Override public BotArena arena(FakePlayer bot) { return this; }
        @Override public void leave(ServerPlayer player) { }
        @Override public void end() { }

        @Override public SpawnPoint respawnPoint(String botName) {
            return new SpawnPoint(level, ground(level, (RANDOM.nextDouble() * 2 - 1) * (radius - 4),
                (RANDOM.nextDouble() * 2 - 1) * (radius - 4)), 0, 0);
        }

        @Override public boolean contains(Vec3 pos) { return Math.abs(pos.x) <= radius && Math.abs(pos.z) <= radius; }

        @Override public void bringInside(FakePlayer bot) {
            Duel.move(bot, new SpawnPoint(level, ground(level, Math.clamp(bot.getX(), 3.0 - radius, radius - 3.0),
                Math.clamp(bot.getZ(), 3.0 - radius, radius - 3.0)), bot.getYRot(), 0));
        }

        @Override public Vec3 center() { return new Vec3(0, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0), 0); }
        @Override public double movementHalfWidth() { return radius - 2; }
    }
}
