package carpetf.bot;

import carpetf.command.BotCommand;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * Checks that need no running server: {@code ./gradlew unitTest} (part of {@code check}). A plain main class, so there
 * is no test framework to download. What needs a server is in the CARPETF_* suites, see docs/GUIDE.md.
 */
public final class UnitTests {
    private interface Test {
        void run(Path folder) throws Exception;
    }

    private static int failed;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Map<String, Test> tests = new java.util.LinkedHashMap<>();
        tests.put("commands", UnitTests::commands);
        tests.put("tier training, reach and trade timing", UnitTests::combat);
        tests.put("dive timing, landing webs and wind discipline", UnitTests::diveCounters);
        tests.put("crystal pvp tier scaling and blast math", UnitTests::crystalPvp);
        tests.put("safe files", UnitTests::safeFiles);
        tests.put("damaged leaderboard is kept", UnitTests::damagedLeaderboard);
        tests.put("leaderboard limit", UnitTests::leaderboardLimit);
        tests.put("options from two threads", UnitTests::optionsFromTwoThreads);
        tests.put("normal world stays where it was used", UnitTests::normalWorldUsed);
        tests.put("nothing running", UnitTests::nothingRunning);
        tests.put("nearest player: the grid picks who the full scan picks", UnitTests::nearestParity);
        tests.put("nearest player: spread out over the whole map", UnitTests::nearestSpread);
        tests.put("grid: moving, leaving and reusing cells", UnitTests::gridMoves);
        tests.put("local mob cap: same answers as the game's own maps", UnitTests::mobCapParity);
        for (Map.Entry<String, Test> test : tests.entrySet()) {
            Path folder = Files.createTempDirectory("fbots-test");
            try {
                var set = FabricLoaderImpl.class.getDeclaredMethod("setGameDir", Path.class);
                set.setAccessible(true);
                set.invoke(FabricLoaderImpl.INSTANCE, folder);
                test.getValue().run(folder);
                System.out.println("PASS " + test.getKey());
            } catch (Throwable e) {
                failed++;
                System.out.println("FAIL " + test.getKey());
                e.printStackTrace(System.out);
            } finally {
                try (Stream<Path> files = Files.walk(folder)) {
                    for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
                }
            }
        }
        System.out.println(tests.size() - failed + " of " + tests.size() + " passed");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void combat(Path folder) {
        check(!Skill.of(Tier.T3, .45f).trained(Technique.EDGE_AIM), "high T3 keeps its baseline");
        check(Skill.of(Tier.T2, -.45f).trained(Technique.EDGE_AIM), "low T2 remembers edge aim");
        check(!Skill.of(Tier.T2, .45f).trained(Technique.INTERCEPT), "T1 intercept gate");
        check(Skill.of(Tier.T1, -.45f).trained(Technique.INTERCEPT), "low T1 cuts off retreats");
        var t0 = Skill.of(Tier.T0, -.45f);
        var boss = Skill.of(Tier.BOSS, -.45f);
        check(t0.perfect() && boss.perfect() && t0.reactionTicks == 1, "T0 and Boss retain execution");
        check(t0.trained(Technique.STOP_HIT) && !t0.trained(Technique.COUNTER_ENTRY), "T0 brake only");
        check(boss.trained(Technique.COUNTER_ENTRY), "Boss reads contact time");
        boss.legacy = true;
        check(!boss.trained(Technique.EDGE_AIM), "legacy baseline");
        var eye = new Vec3(0, 1.62, 0);
        var point = Aim.edgePoint(eye, new Vec3(3.2, 1.35, 0), .6, 1.8);
        check(point.x > 2.9 && point.x < 3 && point.y == eye.y, "aim just inside nearest face");
        var far = Aim.edgePoint(eye, new Vec3(3.6, 1.35, 0), .6, 1.8);
        check(far.distanceTo(eye) > 3, "aim cannot bring an unreachable box into range");
        var ready = new Perception.Seen(Vec3.ZERO, Vec3.ZERO, 12, 13, false, false, false, false, 3);
        var eating = new Perception.Seen(Vec3.ZERO, Vec3.ZERO, 12, 13, true, false, false, false, 3);
        check(BotBrain.tempoThreshold(.97f, ready, 2) == .91f, "take the contested trade");
        check(BotBrain.tempoThreshold(.97f, ready, 4) == .97f, "let the weapon charge");
        check(BotBrain.tempoThreshold(.97f, eating, 0) == .97f, "take full damage against healing");
        check(BotBrain.tempoThreshold(.97f, null, 0) == .97f, "no read without a sample");
    }

    private static Perception.Seen falling(Vec3 at, Vec3 step) {
        return new Perception.Seen(at, step, 0, 0, false, false, false, true, 3);
    }

    private static void diveCounters(Path folder) {
        Skill boss = Skill.of(Tier.BOSS, 0), t3 = Skill.of(Tier.T3, 0);
        Vec3 eye = new Vec3(.5, 1.62, .5);
        AABB body = new AABB(.2, 0, .2, .8, 1.8, .8);
        java.util.function.Predicate<BlockPos> floor = pos -> pos.getY() == -1;
        var dive = falling(new Vec3(4.5, 6, .5), new Vec3(-.25, -.5, 0));
        check(new BlockPos(2, 0, 0).equals(MaceCombat.predictLanding(dive, boss, eye, body, floor)),
            "aim ahead of horizontal travel, not under the diver");
        check(MaceCombat.predictLanding(dive, t3, eye, body, floor) != null, "T3 can read a dive");
        check(MaceCombat.predictLanding(dive, Skill.of(Tier.T4, 0), eye, body, floor) == null, "T4 keeps simpler defenses");
        check(MaceCombat.predictLanding(dive, boss, eye, body, p -> false) == null, "no floor over a void");
        check(new BlockPos(3, 1, 0).equals(MaceCombat.predictLanding(dive, boss, eye, body, p -> p.getY() == 0)),
            "stop at the raised floor");
        for (var miss : List.of(
            falling(new Vec3(.5, 6, .5), new Vec3(0, -.5, 0)),
            falling(new Vec3(5.5, 6, .5), new Vec3(0, -.5, 0)),
            falling(new Vec3(2.5, 6, .5), new Vec3(0, .3, 0)),
            falling(new Vec3(2.5, 6, .5), new Vec3(2, -.5, 0)),
            falling(new Vec3(2.5, 1, .5), new Vec3(0, -1, 0)),
            falling(new Vec3(2.5, 30, .5), new Vec3(0, -.5, 0)))) {
            check(MaceCombat.predictLanding(miss, boss, eye, body, floor) == null, "unsafe or uncertain landing " + miss);
        }
        check(Ranged.windDelay(boss.in(Stance.BERSERK)) == 120 && Ranged.windDelay(t3) > 120,
            "even the fastest wind counter waits at least six seconds");
    }

    private static void crystalPvp(Path folder) {
        check(BotOptions.explosions(), "explosions default on so crystal kits work out of the box");
        BotOptions.setExplosions(false);
        BotOptions.load();
        check(!BotOptions.explosions(), "explosions=false persists across reload");
        BotOptions.setExplosions(true);
        BotOptions.load();
        check(BotOptions.explosions(), "explosions=true persists across reload");

        Skill t5 = Skill.of(Tier.T5, 0), t4 = Skill.of(Tier.T4, 0), t3 = Skill.of(Tier.T3, 0),
            t2 = Skill.of(Tier.T2, 0), t1 = Skill.of(Tier.T1, 0), t0 = Skill.of(Tier.T0, 0),
            boss = Skill.of(Tier.BOSS, 0);
        check(t5.knows(Technique.CRYSTAL) && !t5.knows(Technique.ANCHOR), "T5 crystals slowly, no anchors");
        check(t4.knows(Technique.ANCHOR) && !t4.knows(Technique.HIT_CRYSTAL), "T4 unlocks anchors");
        check(t3.knows(Technique.HIT_CRYSTAL) && !t3.knows(Technique.CHAIN_CRYSTAL), "T3 unlocks hit-crystalling");
        check(t2.knows(Technique.CHAIN_CRYSTAL) && !t2.knows(Technique.COUNTER_CRYSTAL), "T2 unlocks chaining & double-hand");
        check(t1.knows(Technique.COUNTER_CRYSTAL) && !t1.trained(Technique.PERFECT_CRYSTAL), "T1 unlocks counter-crystal");
        check(t0.trained(Technique.PERFECT_CRYSTAL) && boss.trained(Technique.PERFECT_CRYSTAL), "T0 and Boss unlock 1-tick chains");
        check(Explosives.clickPause(t5, true) > Explosives.clickPause(t4, true)
            && Explosives.clickPause(t4, true) > Explosives.clickPause(t3, true)
            && Explosives.clickPause(t3, true) > Explosives.clickPause(t2, true)
            && Explosives.clickPause(t0, true) > Explosives.clickPause(boss, true), "click pause tightens cleanly with tier");
        check(Explosives.maxChains(t5) < Explosives.maxChains(t3)
            && Explosives.maxChains(t3) < Explosives.maxChains(t2)
            && Explosives.maxChains(t2) < Explosives.maxChains(t1)
            && Explosives.maxChains(t1) < Explosives.maxChains(t0)
            && Explosives.maxChains(t0) < Explosives.maxChains(boss), "chain length scales up with tier");
        check(Explosives.blastCooldown(t5) > Explosives.blastCooldown(t4)
            && Explosives.blastCooldown(t4) > Explosives.blastCooldown(t3)
            && Explosives.blastCooldown(t3) > Explosives.blastCooldown(t2)
            && Explosives.blastCooldown(t2) > Explosives.blastCooldown(t1)
            && Explosives.blastCooldown(t1) > Explosives.blastCooldown(t0), "blast cooldown tightens with tier");

        // Vanilla blast math: raw 80 HP unarmored stays 80; full Netherite Prot4 + Blast Prot4 (20 armor, 12 toughness, 20 EPF) ~13.44 HP.
        check(Math.abs(Explosives.applyArmorAndEpf(80f, 0f, 0f, 0f) - 80f) < 0.01f, "unarmored blast");
        float netherite = Explosives.applyArmorAndEpf(80f, 20f, 12f, 20f);
        check(netherite > 12f && netherite < 15f, "netherite blast prot4 reduction: " + netherite);
        float shielded = Explosives.applyArmorAndEpf(20f, 20f, 12f, 20f);
        check(shielded < 2.0f, "feet-covered splash is minimal: " + shielded);
    }

    // --- /bot ---

    private static CommandSourceStack source(PermissionSet permissions) {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, permissions, Component.literal("test"), null);
    }

    private static void commands(Path folder) {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        BotCommand.register(dispatcher);
        CommandSourceStack player = source(PermissionSet.NO_PERMISSIONS);
        CommandSourceStack operator = source(LevelBasedPermissionSet.GAMEMASTER);
        CommandNode<CommandSourceStack> bot = dispatcher.getRoot().getChild("bot");
        check(bot != null, "/bot exists");
        // /bot debug <name> used to hang under /bot spawn <tier> <kit>, and /bot leave needed operator.
        check(dispatcher.findNode(List.of("bot", "debug", "bot")) != null, "/bot debug <name>");
        check(dispatcher.findNode(List.of("bot", "spawn", "tier", "kit", "name")) != null, "/bot spawn <tier> [kit] [name]");
        check(dispatcher.findNode(List.of("bot", "spawn", "tier", "kit", "debug")) == null, "no debug under spawn");
        check(bot.canUse(player) && bot.getChild("leave").canUse(player), "everyone may use /bot leave");
        for (CommandNode<CommandSourceStack> child : bot.getChildren()) {
            if (child.getName().equals("leave")) continue;
            check(!child.canUse(player), "/bot " + child.getName() + " is for operators");
            check(child.canUse(operator), "operators may use /bot " + child.getName());
        }
        for (String literal : List.of("players", "items")) {
            CommandNode<CommandSourceStack> node = dispatcher.findNode(List.of("kill", literal));
            check(!node.canUse(player) && node.canUse(operator), "/kill " + literal + " is for operators");
        }
        check(!dispatcher.getRoot().getChild("tpalll").canUse(player), "/tpalll is for operators");
        var mace = dispatcher.parse("bot spawn t3 dia-v2+mace Diver", operator);
        check(!mace.getReader().canRead() && mace.getExceptions().isEmpty(), "explicit mace variant parses");
        var parsed = dispatcher.parse("bot leave", player);
        check(!parsed.getReader().canRead() && parsed.getExceptions().isEmpty(), "/bot leave parses for a player");
        // Without a server the menu can't open; for a player it must not even try.
        try {
            check(dispatcher.execute("bot", player) == 0, "/bot does nothing for a player");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new AssertionError("/bot for a player: " + e.getMessage());
        }
    }

    // --- files ---

    private static List<String> names(Path folder) throws Exception {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private static void safeFiles(Path folder) throws Exception {
        Path file = folder.resolve("a").resolve("thing.json");
        SafeFiles.write(file, "one", true);
        SafeFiles.write(file, "two \u00e6\u00f8\u00e5", false);
        check(Files.readString(file).equals("two \u00e6\u00f8\u00e5"), "the newest text");
        check(names(file.getParent()).equals(List.of("thing.json")), "no temporary files left");
        Path first = SafeFiles.setAside(file);
        SafeFiles.write(file, "three", false);
        Path second = SafeFiles.setAside(file);
        check(first != null && second != null && !first.equals(second), "two damaged files don't replace each other");
        check(Files.readString(first).startsWith("two") && Files.readString(second).equals("three"), "both kept as they were");
        check(!Files.exists(file), "the damaged file is out of the way");
        check(SafeFiles.setAside(file) == null, "nothing to set aside");
    }

    private static void damagedLeaderboard(Path folder) throws Exception {
        Path config = folder.resolve("config").resolve("carpetf");
        Files.createDirectories(config);
        Path file = config.resolve("leaderboards.json");
        String damaged = "{\"sword\": {\"p:1\": {\"name\": \"Someone\", \"kills\": 41";
        Files.writeString(file, damaged);
        Leaderboard.load();
        Leaderboard.reset(java.util.Optional.empty());
        List<String> kept = names(config).stream().filter(n -> n.contains(".damaged-")).toList();
        check(kept.size() == 1 && Files.readString(config.resolve(kept.get(0))).equals(damaged), "records kept: " + names(config));
        check(Files.readString(file).equals("{}"), "a fresh file is written");
        Files.writeString(file, "{\"sword\": {\"p:1\": null, \"p:2\": {\"name\": \"Fine\", \"kills\": 3}}, \"axe\": null}");
        Leaderboard.load();
        check(Leaderboard.ranked("sword", Leaderboard.Stat.KILLS).size() == 1 && Leaderboard.size("axe") == 0, "empty entries are skipped");
    }

    private static void leaderboardLimit(Path folder) throws Exception {
        StringBuilder json = new StringBuilder("{\"sword\":{\"p:human\":{\"name\":\"Human\",\"deaths\":2},");
        int bots = Leaderboard.MAX_BOTS + 50;
        for (int i = 0; i < bots; i++) {
            // The very first bot has the most kills of all.
            json.append("\"b:bot").append(i).append("\":{\"name\":\"Bot").append(i).append("\",\"bot\":true,\"kills\":")
                .append(i == 0 ? 9999 : 1).append(i == bots - 1 ? "}" : "},");
        }
        Path file = folder.resolve("config").resolve("carpetf").resolve("leaderboards.json");
        SafeFiles.write(file, json.append("}}").toString(), false);
        Leaderboard.load();
        check(Leaderboard.size("sword") == bots + 1, "all loaded");
        Leaderboard.reset(java.util.Optional.of("no such board"));
        int left = Leaderboard.size("sword");
        check(left <= Leaderboard.MAX_BOTS + 1 && left > Leaderboard.MAX_BOTS / 2, "limited: " + left);
        List<String> ranked = Leaderboard.ranked("sword", Leaderboard.Stat.KILLS).stream().map(Leaderboard.Entry::name).toList();
        check(ranked.get(0).equals("Bot0"), "the best bot stays although it is the oldest");
        check(ranked.contains("Bot" + (bots - 1)), "the newest stays");
        check(Files.readString(file).contains("\"Human\""), "players always stay");
    }

    // --- the client's screens change options from the render thread ---

    private static void optionsFromTwoThreads(Path folder) throws Exception {
        AtomicBoolean stop = new AtomicBoolean();
        AtomicReference<Throwable> problem = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            var random = net.minecraft.util.RandomSource.create();
            try {
                while (!stop.get()) {
                    check(!BotOptions.randomTiers().isEmpty(), "the pool is never empty");
                    BotOptions.randomTier(random);
                    BotOptions.randomTiersText();
                }
            } catch (Throwable e) {
                problem.set(e);
            }
        });
        Runnable toggler = () -> {
            try {
                for (int i = 0; i < 150; i++) {
                    for (Tier tier : new Tier[] {Tier.T5, Tier.T4, Tier.T3, Tier.T2, Tier.T1, Tier.T0}) BotOptions.toggleRandomTier(tier);
                    BotOptions.setCleanup(i % 2 == 0);
                }
            } catch (Throwable e) {
                problem.set(e);
            }
        };
        Thread a = new Thread(toggler), b = new Thread(toggler);
        reader.start();
        a.start();
        b.start();
        a.join();
        b.join();
        stop.set(true);
        reader.join();
        if (problem.get() != null) throw new AssertionError("failed", problem.get());
        List<Tier> pool = BotOptions.randomTiers();
        BotOptions.load();
        check(BotOptions.randomTiers().equals(pool), "the file says the same as memory");
        for (Tier tier : pool.subList(1, pool.size())) check(BotOptions.toggleRandomTier(tier), "can remove " + tier);
        check(!BotOptions.toggleRandomTier(pool.get(0)), "the last tier can't be removed");
    }

    private static void normalWorldUsed(Path folder) throws Exception {
        Path saves = folder.resolve("saves");
        check(!NormalWorld.usedIn(saves), "no saves folder");
        Files.createDirectories(saves.resolve("Never"));
        SafeFiles.write(saves.resolve("Old").resolve("carpetf_normal.json"), "{}", false);
        check(!NormalWorld.usedIn(saves), "an empty file means nobody has been there");
        SafeFiles.write(saves.resolve("Used").resolve("carpetf_normal.json"), "{\"id\": {\"normal\": {\"x\": 1}}}", false);
        check(NormalWorld.usedIn(saves), "someone has been there");
    }

    private static void nothingRunning(Path folder) {
        check(BotManager.current() == null && !BotManager.running() && !BotManager.hasBots(), "no server");
        BotOptions.setClassicEngine(true);
        BotOptions.setClassicEngine(false);
        check(KitRegistry.all().isEmpty() && KitRegistry.names().isEmpty(), "no kits before a server started");
        check(!PlayerRecovery.pending(new java.util.UUID(1, 2)), "nothing pending");
        PlayerRecovery.discard(new java.util.UUID(1, 2));
        BotManager.stopped();
    }

    // --- 500 bots: the shortcuts must give the same answers as the plain loops they replace ---

    private static final class Dot {
        double x, y, z;
        int order, cx, cz;
        boolean hidden;
    }

    private static final class DotGrid extends CellGrid<Dot> {
        @Override protected double x(Dot d) { return d.x; }
        @Override protected double y(Dot d) { return d.y; }
        @Override protected double z(Dot d) { return d.z; }
        @Override protected int order(Dot d) { return d.order; }

        void fill(List<Dot> dots) {
            reset();
            for (Dot d : dots) {
                d.cx = cellOf(d.x);
                d.cz = cellOf(d.z);
                add(d.cx, d.cz, d);
            }
        }
    }

    /** EntityGetter.getNearestPlayer, word for word. */
    private static Dot reference(List<Dot> dots, double x, double y, double z, double range, java.util.function.Predicate<Dot> test) {
        double best = -1.0;
        Dot result = null;
        for (Dot d : dots) {
            if (test == null || test.test(d)) {
                double xd = d.x - x, yd = d.y - y, zd = d.z - z;
                double dist = xd * xd + yd * yd + zd * zd;
                if ((range < 0.0 || dist < range * range) && (best == -1.0 || dist < best)) {
                    best = dist;
                    result = d;
                }
            }
        }
        return result;
    }

    private static List<Dot> dots(java.util.Random random, int count, double size, boolean blocky) {
        List<Dot> dots = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            Dot d = new Dot();
            d.x = (random.nextDouble() * 2 - 1) * size;
            d.y = random.nextInt(4) - 60;
            d.z = (random.nextDouble() * 2 - 1) * size;
            // Whole numbers: many exact ties, and players exactly on the edge of a cell.
            if (blocky) {
                d.x = Math.floor(d.x / 4) * 4;
                d.z = Math.floor(d.z / 4) * 4;
            }
            d.order = i;
            d.hidden = random.nextInt(5) == 0;
            dots.add(d);
        }
        return dots;
    }

    private static int compare(java.util.Random random, DotGrid grid, List<Dot> dots, double size, boolean blocky, int queries) {
        int found = 0;
        double[] ranges = {-1, 0, 3, 8, 16, 32, 128};
        for (int q = 0; q < queries; q++) {
            double x = (random.nextDouble() * 2 - 1) * size, y = random.nextInt(20) - 64, z = (random.nextDouble() * 2 - 1) * size;
            if (blocky) {
                x = Math.floor(x);
                z = Math.floor(z);
            }
            double range = ranges[random.nextInt(ranges.length)];
            java.util.function.Predicate<Dot> test = random.nextBoolean() ? null : d -> !d.hidden;
            Dot want = reference(dots, x, y, z, range, test);
            Dot got = grid.nearest(x, y, z, range, test, null);
            check(got == want, "query " + q + " at " + x + " " + y + " " + z + " range " + range + ": "
                + (want == null ? "nobody" : want.order) + " expected, got " + (got == null ? "nobody" : got.order));
            if (want != null) found++;
        }
        return found;
    }

    private static void nearestParity(Path folder) {
        java.util.Random random = new java.util.Random(20261222);
        int found = 0;
        for (int round = 0; round < 60; round++) {
            boolean blocky = round % 2 == 0;
            double size = new double[] {10, 40, 120, 400}[round % 4];
            List<Dot> dots = dots(random, new int[] {0, 1, 32, 100, 500}[round % 5], size, blocky);
            DotGrid grid = new DotGrid();
            grid.fill(dots);
            found += compare(random, grid, dots, size * 2, blocky, 1500);
        }
        check(found > 20000, "enough queries had an answer: " + found);
    }

    private static void nearestSpread(Path folder) {
        java.util.Random random = new java.util.Random(7);
        // Cells are tens of thousands apart: walking rings of empty cells would never end.
        List<Dot> dots = dots(random, 64, 2.9e7, false);
        DotGrid grid = new DotGrid();
        grid.fill(dots);
        long start = System.nanoTime();
        compare(random, grid, dots, 3e7, false, 20000);
        check(System.nanoTime() - start < 5_000_000_000L, "far apart stays fast");
        // Someone already found outside the grid (a real player) wins, or loses ties by order.
        Dot human = new Dot();
        human.order = -1;
        Dot bot = new Dot();
        bot.order = 1;
        grid.fill(List.of(bot));
        check(grid.nearest(1, 0, 0, -1, null, human) == human, "on a tie the earlier one stays");
        human.order = 5;
        check(grid.nearest(1, 0, 0, -1, null, human) == bot, "on a tie an earlier bot wins");
        human.x = 0.5;
        check(grid.nearest(1, 0, 0, -1, null, human) == human, "the closer one wins");
    }

    private static void gridMoves(Path folder) {
        java.util.Random random = new java.util.Random(99);
        List<Dot> dots = dots(random, 200, 100, false);
        DotGrid grid = new DotGrid();
        grid.fill(dots);
        for (int step = 0; step < 300; step++) {
            for (int i = 0; i < 20; i++) {
                Dot d = dots.get(random.nextInt(dots.size()));
                boolean far = random.nextInt(10) == 0;
                d.x += (random.nextDouble() - 0.5) * (far ? 900 : 12);
                d.z += (random.nextDouble() - 0.5) * (far ? 900 : 12);
                int cx = CellGrid.cellOf(d.x), cz = CellGrid.cellOf(d.z);
                grid.move(d, d.cx, d.cz, cx, cz);
                d.cx = cx;
                d.cz = cz;
            }
            compare(random, grid, dots, 200, false, 40);
        }
        grid.reset();
        check(grid.nearest(0, 0, 0, -1, null, null) == null, "nobody left after a reset");
    }

    private static void mobCapParity(Path folder) {
        java.util.Random random = new java.util.Random(5);
        int[] max = {70, 10, 15, 5, 5, 20, 5};
        int yes = 0, no = 0;
        for (int round = 0; round < 40; round++) {
            int players = new int[] {1, 16, 100, 500}[round % 4];
            double[] x = new double[players], z = new double[players];
            for (int i = 0; i < players; i++) {
                x[i] = (random.nextDouble() * 2 - 1) * 300;
                z[i] = (random.nextDouble() * 2 - 1) * 300;
                if (i % 7 == 0) x[i] = Math.floor(x[i] / 8) * 8;
            }
            MobCap cap = new MobCap(x, z, players, max.length);
            // The game's way: the players near a chunk, and a count per player and kind of mob.
            Map<Integer, int[]> counts = new java.util.HashMap<>();
            for (int step = 0; step < 4000; step++) {
                int cx = random.nextInt(50) - 25, cz = random.nextInt(50) - 25, kind = random.nextInt(max.length);
                List<Integer> near = new java.util.ArrayList<>();
                for (int i = 0; i < players; i++) {
                    double xd = (cx * 16 + 8) - x[i], zd = (cz * 16 + 8) - z[i];
                    if (xd * xd + zd * zd < 16384.0) near.add(i);
                }
                if (random.nextInt(3) == 0) {
                    boolean want = false;
                    for (int i : near) {
                        int[] c = counts.get(i);
                        if (c == null || c[kind] < max[kind]) {
                            want = true;
                            break;
                        }
                    }
                    check(cap.canSpawn(cx, cz, kind, max[kind]) == want, "round " + round + " step " + step);
                    if (want) yes++;
                    else no++;
                } else {
                    for (int i : near) counts.computeIfAbsent(i, k -> new int[max.length])[kind]++;
                    cap.add(cx, cz, kind);
                }
            }
        }
        check(yes > 1000 && no > 1000, "both answers happen: " + yes + " / " + no);
    }
}
