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
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * TEST ONLY ({@code CARPETF_BORDER=1}): bots that fight right next to a zone border (the edge of an arena or of the
 * spawn), with nothing telling them where the border is except the zone itself (like duel and spawn bots). Each
 * scenario watches the bots and counts the seconds a bot is "broken": it has a target, the target is not in reach,
 * and it has barely moved. Prints {@code BORDERTEST} lines and {@code BORDERTEST DONE pass=n fail=m}, then stops.
 */
public final class BorderTests {
    private static final int X = 6000, Z = 6000, Y = 200, PLATFORM = 40;
    private static final int SIZE = 40;
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static int wait;
    private static int pass, fail;
    private static Zone zone;
    private static final Map<String, Vec3> last = new HashMap<>();
    private static final Map<String, Integer> broken = new HashMap<>();
    private static final Map<String, Float> damageTaken = new HashMap<>();
    private static int clampsAtStart;

    private record Step(int delay, Runnable action) {
    }

    private BorderTests() {
    }

    public static void install() {
        if (System.getenv("CARPETF_BORDER") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            run(server, "forceload add 5920 5920 6080 6080");
            run(server, "gamerule advance_time false");
            plan(server);
            wait = 200;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (STEPS.isEmpty() || --wait > 0) return;
            Step step = STEPS.poll();
            try {
                step.action().run();
            } catch (RuntimeException e) {
                result("exception", false, e.toString());
                CarpetF.LOGGER.error("BORDERTEST step failed", e);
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
        CarpetF.LOGGER.info("BORDERTEST {} {} {}", name, ok ? "PASS" : "FAIL", detail);
    }

    private static FakePlayer spawn(ServerLevel level, String name, String kit, Tier tier, BotMode mode, double x, double z, boolean zoned) {
        Kit k = KitRegistry.find(kit).orElse(KitRegistry.defaultKit());
        BotSettings settings = BotSettings.defaults().withKit(k).withTier(tier).withMode(mode).withRespawn(false)
            .withInvincible(mode == BotMode.IDLE);
        BotManager.get().spawn(name, settings, new SpawnPoint(level, new Vec3(x, Y, z), 0, 0));
        FakePlayer bot = BotManager.get().player(name);
        if (zoned && bot != null) Zones.assign(bot, zone);
        return bot;
    }

    private static double toBorder(FakePlayer bot) {
        Vec3 c = zone.center();
        return zone.borderHalf() - Math.max(Math.abs(bot.getX() - c.x), Math.abs(bot.getZ() - c.z));
    }

    /** Every second: where each bot is, what it does, and whether it is stuck. */
    private static void watch(String scenario, List<String> names, int seconds) {
        then(1, () -> {
            last.clear();
            broken.clear();
            damageTaken.clear();
            clampsAtStart = Zones.clampCount();
        });
        for (int s = 1; s <= seconds; s++) {
            int second = s;
            then(20, () -> {
                for (String name : names) {
                    FakePlayer bot = BotManager.get().player(name);
                    if (bot == null || !bot.isAlive()) continue;
                    Vec3 before = last.getOrDefault(name, bot.position());
                    double moved = bot.position().subtract(before).horizontalDistance();
                    last.put(name, bot.position());
                    var target = bot.currentTarget();
                    double dist = target == null ? -1 : bot.position().subtract(target.position()).horizontalDistance();
                    // A target high in the air (a mace launch) is waited for, not chased: not stuck.
                    boolean grounded = target != null && Math.abs(target.getY() - bot.getY()) < 2;
                    if (grounded && dist > 4 && moved < 0.5) broken.merge(name, 1, Integer::sum);
                    CarpetF.LOGGER.info(String.format(Locale.ROOT,
                        "BORDERTEST %s t=%d %s at %.1f %.1f %.1f border %.1f hp %.0f target %s dist %.1f moved %.1f | %s",
                        scenario, second, name, bot.getX(), bot.getY(), bot.getZ(), toBorder(bot), bot.getHealth(),
                        target == null ? "-" : Duel.name(target), dist, moved, bot.busyWith()));
                }
            });
        }
    }

    private static void judge(String scenario, List<String> fighters, int allowed) {
        then(1, () -> {
            int worst = 0;
            StringBuilder detail = new StringBuilder();
            for (String name : fighters) {
                int b = broken.getOrDefault(name, 0);
                worst = Math.max(worst, b);
                FakePlayer bot = BotManager.get().player(name);
                detail.append(name).append(" stuck ").append(b).append("s")
                    .append(bot == null || !bot.isAlive() ? " (dead)" : String.format(Locale.ROOT, " hp %.0f", bot.getHealth())).append("; ");
            }
            detail.append("clamped ").append(Zones.clampCount() - clampsAtStart);
            result(scenario, worst <= allowed, detail.toString());
            BotManager.get().removeAll();
        });
    }

    private static void plan(MinecraftServer server) {
        ServerLevel level = server.overworld();
        double half = SIZE / 2.0;
        then(1, () -> {
            for (int x = -PLATFORM; x <= PLATFORM; x++) {
                for (int z = -PLATFORM; z <= PLATFORM; z++) {
                    level.setBlockAndUpdate(new BlockPos(X + x, Y - 1, Z + z), Blocks.STONE.defaultBlockState());
                    for (int y = Y; y < Y + 12; y++) level.setBlockAndUpdate(new BlockPos(X + x, y, Z + z), Blocks.AIR.defaultBlockState());
                }
            }
            zone = new Zone("border-test", level, X + 0.5, Z + 0.5, SIZE).protectedBelowY(Y - 1).buildMaxY(Y + 12);
            Zones.register(zone);
        });
        // 1. Two fighters start pressed against the east border.
        then(5, () -> {
            spawn(level, "EdgeA", "beast", Tier.T3, BotMode.FFA, X + half - 0.6, Z - 4, true);
            spawn(level, "EdgeB", "beast", Tier.T3, BotMode.FFA, X + half - 0.6, Z + 4, true);
        });
        watch("edge", List.of("EdgeA", "EdgeB"), 40);
        judge("edge", List.of("EdgeA", "EdgeB"), 4);
        // 2. Its target stands just outside the border (a player at spawn's edge, a bot outside an arena).
        then(10, () -> {
            spawn(level, "Inside", "beast", Tier.T3, BotMode.FFA, X + half - 6, Z, true);
            spawn(level, "Outside", "beast", Tier.T3, BotMode.IDLE, X + half + 3, Z, false);
        });
        watch("outside", List.of("Inside"), 25);
        judge("outside", List.of("Inside"), 4);
        // 3. Fighting into a corner.
        then(10, () -> {
            spawn(level, "CornerA", "beast", Tier.T2, BotMode.FFA, X + half - 1, Z + half - 1, true);
            spawn(level, "CornerB", "beast", Tier.T2, BotMode.FFA, X + half - 5, Z + half - 5, true);
        });
        watch("corner", List.of("CornerA", "CornerB"), 40);
        judge("corner", List.of("CornerA", "CornerB"), 4);
        // 4. Mace bots launch and smash near the border.
        then(10, () -> {
            spawn(level, "MaceA", "mace", Tier.T1, BotMode.FFA, X + half - 2, Z - 3, true);
            spawn(level, "MaceB", "mace", Tier.T1, BotMode.FFA, X + half - 2, Z + 3, true);
        });
        watch("mace", List.of("MaceA", "MaceB"), 40);
        judge("mace", List.of("MaceA", "MaceB"), 4);
        // 5. SMP kit (webs, pearls, potions) near the border.
        then(10, () -> {
            spawn(level, "SmpA", "dia-smp", Tier.T2, BotMode.FFA, X + half - 2, Z - 3, true);
            spawn(level, "SmpB", "dia-smp", Tier.T2, BotMode.FFA, X + half - 2, Z + 3, true);
        });
        watch("smp", List.of("SmpA", "SmpB"), 40);
        judge("smp", List.of("SmpA", "SmpB"), 4);
        then(1, () -> {
            Zones.unregister(zone);
            CarpetF.LOGGER.info("BORDERTEST DONE pass={} fail={}", pass, fail);
            server.halt(false);
        });
    }
}
