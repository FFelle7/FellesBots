package carpetf.bot;

import carpetf.CarpetF;
import carpetf.zone.Zone;
import carpetf.zone.Zones;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * TEST ONLY ({@code CARPETF_ROYALE="solos,spread,seconds[,tick rate]"}): a Rift Royale with bots alone, to see whether
 * they find each other. Prints a {@code ROYALETEST} line every 30 game seconds: who is left, who has a target, who stands
 * around (no target and under 3 blocks moved in 5 seconds) and how far away the next opponent is; then stops the server.
 */
public final class RoyaleTests {
    private static final int SAMPLE = 20;
    private static final String HOST = "RoyaleHost";
    private static int solos, spread, seconds, rate;
    private static int waited;
    private static int fightTicks;
    private static int samples, idleSamples, targetSamples;
    private static int firstTarget = -1, firstLoss = -1;
    private static int started;
    private static double tickNanos, worstNanos;
    private static final Map<String, ArrayDeque<Vec3>> TRAIL = new HashMap<>();

    private RoyaleTests() {
    }

    static {
        String spec = System.getenv("CARPETF_ROYALE");
        if (spec != null) {
            String[] part = spec.split(",");
            solos = Integer.parseInt(part[0]);
            spread = Integer.parseInt(part[1]);
            seconds = Integer.parseInt(part[2]);
            rate = part.length > 3 ? Integer.parseInt(part[3]) : 20;
        }
    }

    public static void install() {
        if (solos == 0) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> run(server, "tick rate " + rate));
        ServerTickEvents.END_SERVER_TICK.register(RoyaleTests::tick);
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void log(String text, Object... args) {
        CarpetF.LOGGER.info("ROYALETEST " + String.format(Locale.ROOT, text, args));
    }

    private static void tick(MinecraftServer server) {
        waited++;
        BotManager manager = BotManager.get();
        if (waited == 100) {
            SpawnPoint at = new SpawnPoint(server.overworld(), new Vec3(0.5, 120, 0.5), 0, 0);
            manager.spawn(HOST, BotSettings.defaults().withMode(BotMode.IDLE).withInvincible(true).withRespawn(false), at);
            return;
        }
        if (waited < 140) return;
        if (waited == 140) {
            Kit kit = KitRegistry.all().stream().filter(k -> k.name().equalsIgnoreCase("smp")).findFirst().orElse(KitRegistry.all().iterator().next());
            log("start kit %s solos %d spread %d: %s", kit.name(), solos, spread,
                Royale.start(manager.player(HOST), new Royale.Settings(kit, null, 1, solos, spread)).orElse("ok"));
            return;
        }
        if (!Royale.running()) {
            finish(server, "over");
            return;
        }
        List<FakePlayer> bots = new ArrayList<>();
        for (String name : manager.names()) {
            FakePlayer bot = manager.player(name);
            if (bot != null && bot.isAlive() && !name.equals(HOST) && Royale.isInRoyale(bot) && bot.settings().mode() == BotMode.FFA) bots.add(bot);
        }
        if (bots.isEmpty()) return;
        if (started == 0) started = bots.size();
        fightTicks++;
        tickNanos += server.getCurrentSmoothedTickTime();
        worstNanos = Math.max(worstNanos, server.getCurrentSmoothedTickTime());
        if (firstLoss < 0 && bots.size() < started) firstLoss = fightTicks;
        if (fightTicks % SAMPLE != 0) return;
        List<String> idle = new ArrayList<>();
        int withTarget = 0;
        double nearest = 0;
        for (FakePlayer bot : bots) {
            ArrayDeque<Vec3> trail = TRAIL.computeIfAbsent(Duel.name(bot), n -> new ArrayDeque<>());
            trail.addLast(bot.position());
            if (trail.size() > 6) trail.removeFirst();
            double best = 9999;
            for (FakePlayer other : bots) if (other != bot) best = Math.min(best, other.distanceTo(bot));
            nearest += best;
            samples++;
            ServerPlayer target = bot.currentTarget();
            if (target != null) {
                withTarget++;
                targetSamples++;
                if (firstTarget < 0) firstTarget = fightTicks;
            } else if (trail.size() == 6 && trail.peekFirst().subtract(bot.position()).horizontalDistance() < 3) {
                idleSamples++;
                Zone zone = Zones.of(bot);
                idle.add(String.format(Locale.ROOT, "%.0f from middle%s%s", zone == null ? -1 : bot.position().subtract(zone.center()).horizontalDistance(),
                    bot.isInWater() ? " in water" : "", bot.isUsingItem() ? " using item" : ""));
            }
        }
        if (fightTicks % 1200 == 0) {
            for (FakePlayer bot : bots) {
                ArrayDeque<Vec3> trail = TRAIL.get(Duel.name(bot));
                if (bot.currentTarget() == null && trail != null && trail.size() == 6 && trail.peekFirst().subtract(bot.position()).horizontalDistance() < 3) log("  stuck %s", describe(bot));
            }
        }
        if (fightTicks % 600 == 0) {
            log("%d s: %d left, %d with a target, %d standing around, next opponent %.0f blocks away, tick %.1f ms | %s", fightTicks / 20, bots.size(), withTarget,
                idle.size(), nearest / bots.size(), tickNanos / fightTicks, String.join("; ", idle.subList(0, Math.min(6, idle.size()))));
        }
        if (fightTicks >= seconds * 20) finish(server, bots.size() + " left at the time limit");
    }

    /** What is around a bot that does not move: for each side, how high the ground is there compared with its feet. */
    private static String describe(FakePlayer bot) {
        var level = bot.level();
        var feet = bot.blockPosition();
        StringBuilder out = new StringBuilder(Duel.name(bot) + " at " + feet.toShortString() + " in " + level.getBlockState(feet).getBlock().getName().getString()
            + " on " + level.getBlockState(feet.below()).getBlock().getName().getString() + (bot.onGround() ? "" : " (in the air)") + String.format(Locale.ROOT, " hp %.0f ground around", bot.getHealth()));
        for (int dz = -2; dz <= 2; dz++) {
            out.append(" [");
            for (int dx = -2; dx <= 2; dx++) {
                int y = 12;
                while (y > -20 && !BotWorld.blocksMovement(level, feet.offset(dx, y - 1, dz))) y--;
                out.append(dx == -2 ? "" : " ").append(y);
            }
            out.append("]");
        }
        return out + " | " + bot.busyWith();
    }

    private static void finish(MinecraftServer server, String how) {
        if (solos == 0) return;
        solos = 0;
        log("DONE %s after %d s; first target %d s, first knockout %d s; standing around %.1f%% of the time, with a target %.1f%%; tick mean %.1f ms, worst %.1f ms",
            how, fightTicks / 20, firstTarget / 20, firstLoss / 20, 100.0 * idleSamples / Math.max(1, samples), 100.0 * targetSamples / Math.max(1, samples),
            tickNanos / Math.max(1, fightTicks), worstNanos);
        server.halt(false);
    }
}
