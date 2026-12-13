package carpetf.bot;

import carpetf.CarpetF;
import carpetf.zone.Zone;
import carpetf.zone.Zones;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * TEST ONLY ({@code CARPETF_ROAM=1}): bots with nothing to do, on a stone platform high in the air and on natural ground.
 * Prints {@code ROAMTEST <name> PASS|FAIL <detail>} and {@code ROAMTEST DONE pass=n fail=m}, then stops the server.
 */
public final class RoamTests {
    private static final int X = 5000, Z = 5000, Y = 250, HALF = 58;
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static int wait;
    private static int pass, fail;
    private static double walked, furthest, lowest;
    private static Vec3 last = Vec3.ZERO, home = Vec3.ZERO;
    private static int found = -1;

    private record Step(int delay, Runnable action) {
    }

    private RoamTests() {
    }

    public static void install() {
        if (System.getenv("CARPETF_ROAM") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            run(server, "forceload add 4920 4920 5080 5080");
            run(server, "forceload add -80 -80 80 80");
            run(server, "tick rate 60");
            plan(server);
            wait = 300;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (STEPS.isEmpty() || --wait > 0) return;
            Step step = STEPS.poll();
            try {
                step.action().run();
            } catch (RuntimeException e) {
                result("exception", false, e.toString());
                CarpetF.LOGGER.error("ROAMTEST step failed", e);
            }
            wait = STEPS.isEmpty() ? 0 : STEPS.peek().delay();
        });
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void then(int delay, Runnable action) {
        STEPS.add(new Step(delay, action));
    }

    private static void result(String name, boolean ok, String detail) {
        if (ok) pass++; else fail++;
        CarpetF.LOGGER.info("ROAMTEST {} {} {}", name, ok ? "PASS" : "FAIL", detail);
    }

    private static FakePlayer spawn(String name, BotMode mode, ServerLevel level, double x, double y, double z) {
        BotManager.get().spawn(name, BotSettings.defaults().withMode(mode).withRespawn(false), new SpawnPoint(level, new Vec3(x, y, z), 0, 0));
        return BotManager.get().player(name);
    }

    /** Watches a bot for some seconds: how far it walked in all, how far from where it began, and its lowest health. */
    private static void watch(String name, int seconds) {
        then(1, () -> {
            home = last = BotManager.get().player(name).position();
            walked = furthest = 0;
            lowest = 99;
        });
        for (int i = 0; i < seconds * 4; i++) {
            then(5, () -> {
                FakePlayer bot = BotManager.get().player(name);
                if (bot == null) {
                    lowest = 0;
                    return;
                }
                walked += bot.position().subtract(last).horizontalDistance();
                last = bot.position();
                furthest = Math.max(furthest, Math.max(Math.abs(last.x - home.x), Math.abs(last.z - home.z)));
                lowest = Math.min(lowest, bot.getHealth());
            });
        }
    }

    private static String seen() {
        return String.format(Locale.ROOT, "walked %.0f, at most %.0f from its start, lowest health %.0f, now at %.0f %.0f %.0f", walked, furthest, lowest, last.x, last.y, last.z);
    }

    private static void plan(MinecraftServer server) {
        ServerLevel level = server.overworld();
        then(1, () -> {
            for (int x = -HALF; x <= HALF; x++) for (int z = -HALF; z <= HALF; z++) level.setBlockAndUpdate(new BlockPos(X + x, Y - 1, Z + z), Blocks.STONE.defaultBlockState());
            spawn("Punch", BotMode.IDLE, level, X, Y, Z);
        });
        watch("Punch", 10);
        then(1, () -> {
            result("idle-mode stays", walked < 1, seen());
            BotManager.get().remove("Punch");
            spawn("Walker", BotMode.FFA, level, X, Y, Z);
        });
        watch("Walker", 90);
        then(1, () -> {
            result("ffa wanders near home", walked > 120 && furthest > 12 && furthest < 44 && lowest >= 20 && last.y >= Y - 0.1, seen());
            BotManager.get().remove("Walker");
        });
        then(10, () -> {
            // Beside the edge of the platform: the leash would let it walk off, the drop must not.
            spawn("Edge", BotMode.FIGHT, level, X + HALF - 4, Y, Z);
        });
        watch("Edge", 90);
        then(1, () -> {
            result("fight wanders, not off the edge", walked > 80 && lowest >= 20 && last.y >= Y - 0.1, seen());
            BotManager.get().remove("Edge");
        });
        Zone[] zone = new Zone[1];
        int[] clamps = new int[1];
        then(10, () -> {
            zone[0] = new Zone("roam", level, X + 0.5, Z + 0.5, 36);
            Zones.register(zone[0]);
            Zones.assign(spawn("Held", BotMode.FFA, level, X + 10, Y, Z + 10), zone[0]);
            clamps[0] = Zones.clampCount();
        });
        watch("Held", 60);
        then(1, () -> {
            result("stays in its zone", walked > 50 && zone[0].contains(last) && Zones.clampCount() == clamps[0], seen() + " clamped " + (Zones.clampCount() - clamps[0]));
            BotManager.get().remove("Held");
            Zones.unregister(zone[0]);
        });
        then(10, () -> {
            spawn("FarA", BotMode.FFA, level, X - 22, Y, Z);
            spawn("FarB", BotMode.FFA, level, X + 22, Y, Z);
        });
        for (int i = 1; i <= 60; i++) {
            int tick = i;
            then(1, () -> {
                FakePlayer a = BotManager.get().player("FarA");
                if (found < 0 && a != null && a.currentTarget() != null) found = tick;
            });
        }
        then(1, () -> {
            result("bots see each other at 44 blocks", found >= 0 && found < 30, "after " + found + " ticks");
            BotManager.get().remove("FarA");
            BotManager.get().remove("FarB");
        });
        then(10, () -> {
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
            spawn("Nature", BotMode.FFA, level, 0.5, y, 0.5);
        });
        watch("Nature", 120);
        then(1, () -> {
            // 40 is where it may choose to walk; the way round a hill can lead a little further.
            result("natural ground", walked > 120 && furthest < 60 && lowest >= 16, seen());
            BotManager.get().remove("Nature");
            CarpetF.LOGGER.info("ROAMTEST DONE pass={} fail={}", pass, fail);
            server.halt(false);
        });
    }
}
