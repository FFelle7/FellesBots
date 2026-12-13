package carpetf;

import carpetf.bot.BotManager;
import carpetf.bot.BotMode;
import carpetf.bot.BotSettings;
import carpetf.bot.FakePlayer;
import carpetf.bot.Kit;
import carpetf.bot.KitRegistry;
import carpetf.bot.SpawnPoint;
import carpetf.bot.Tier;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * TEST ONLY, not shipped: headless bot-vs-bot tournaments, enabled with the CARPETF_TEST env var, e.g.
 * {@code CARPETF_TEST="beast:t4-Lt4,boss-Lboss|dia-smp:boss-t4"}. A tier written as L... is a "legacy" bot that plays
 * without the combat-rework techniques, for A/B comparisons. CARPETF_ROUNDS fights per pairing, CARPETF_ARENAS at once.
 * {@code +champion} gives a side the raid boss form (see {@code carpetf.bot.Champion}), scaled to the other side;
 * {@code +champion_health_reach_knockback_speed_damage_regen_resist} tries other numbers.
 * A kit ending in +lava or +void fights on a 13 x 13 island ringed by a five-block lava moat or void chasm, to test
 * hazard awareness; how each side died is counted (COUNT ... death lava / void / player).
 */
final class TestHarness {
    /** prefix: "L" legacy, "N" new, "X" new plus experimental techniques; flags: test switches, see Experiments. */
    /** count: how many bots of this tier on the side ("2t5" is two Tier 5 bots against the other side). */
    private record Side(Tier tier, String prefix, java.util.Set<String> flags, int count) {
        String id() {
            return (count > 1 ? count + "x" : "") + (prefix.equals("N") ? "" : prefix) + tier.id() + (flags.isEmpty() ? "" : "+" + String.join("+", flags));
        }
    }

    private record Fight(String kit, Side a, Side b) {
    }

    private static final class Slot {
        Fight fight;
        String nameA;
        String nameB;
        java.util.List<String> sideA = new java.util.ArrayList<>();
        java.util.List<String> sideB = new java.util.ArrayList<>();
        int started;
        int freeAt;
    }

    /** wins A, wins B, draws, total ticks, fights, damage by A (x10), damage by B (x10) */
    private static final Map<String, long[]> RESULTS = new LinkedHashMap<>();
    private static final Map<String, Double> DAMAGE = new HashMap<>();
    private static final int TIMEOUT = 20 * Integer.parseInt(System.getenv().getOrDefault("CARPETF_TIMEOUT", "300"));
    private static final Map<String, Double> SELF = new LinkedHashMap<>();
    private static final Deque<Fight> QUEUE = new ArrayDeque<>();
    private static Slot[] slots;
    private static int counter;
    /** CARPETF_SEED: personalities come from this seed, and every second fight swaps them between the sides. */
    private static final long SEED = Long.parseLong(System.getenv().getOrDefault("CARPETF_SEED", "20261204"));
    private static final Map<String, Integer> FIGHT_NUMBER = new HashMap<>();
    private static boolean started;

    private TestHarness() {
    }

    static void install() {
        String spec = System.getenv("CARPETF_TEST");
        if (spec == null || spec.isBlank()) {
            return;
        }
        int rounds = Integer.parseInt(System.getenv().getOrDefault("CARPETF_ROUNDS", "10"));
        int arenas = Integer.parseInt(System.getenv().getOrDefault("CARPETF_ARENAS", "8"));
        for (String group : spec.split("\\|")) {
            String[] parts = group.split(":");
            for (String pair : parts[1].split(",")) {
                String[] tiers = pair.split("-");
                Fight fight = new Fight(parts[0], side(tiers[0]), side(tiers[1]));
                RESULTS.put(key(fight), new long[7]);
                for (int i = 0; i < rounds; i++) {
                    // Alternate who stands on which side.
                    QUEUE.add(i % 2 == 0 ? fight : fight);
                }
            }
        }
        slots = new Slot[arenas];
        for (int i = 0; i < arenas; i++) {
            slots[i] = new Slot();
        }
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, damage, blocked) -> {
            if (!blocked && entity == source.getEntity() && entity instanceof carpetf.bot.FakePlayer self) {
                String name = self.getGameProfile().name();
                SELF.merge(name.charAt(0) + name.substring(1, 2) + " " + carpetf.bot.Experiments.FLAGS.get(name), (double) damage, Double::sum);
                return;
            }
            if (!blocked && entity instanceof ServerPlayer && source.getEntity() instanceof ServerPlayer attacker) {
                DAMAGE.merge(attacker.getGameProfile().name(), (double) damage, Double::sum);
                if (System.getenv("CARPETF_DEBUG") != null) {
                    CarpetF.LOGGER.info(String.format(Locale.ROOT, "HIT t=%d %s -> %s base %.2f dmg %.2f hp %.2f abs %.2f air %b fall %.2f sprint %b with %s blocking %b",
                        attacker.level().getServer().getTickCount(), attacker.getGameProfile().name(),
                        ((ServerPlayer) entity).getGameProfile().name(), base, damage, entity.getHealth(),
                        entity.getAbsorptionAmount(), !attacker.onGround(), attacker.fallDistance, attacker.isSprinting(),
                        attacker.getMainHandItem().getItem(), entity.isBlocking()));
                }
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof carpetf.bot.FakePlayer bot) {
                String cause = source.is(net.minecraft.world.damagesource.DamageTypes.LAVA)
                    || source.is(net.minecraft.world.damagesource.DamageTypes.ON_FIRE)
                    || source.is(net.minecraft.world.damagesource.DamageTypes.IN_FIRE) ? "lava"
                    : source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD) ? "void"
                    : source.is(net.minecraft.world.damagesource.DamageTypes.FALL) ? "fall" : "player";
                carpetf.bot.Experiments.count(bot, "death " + cause);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            for (int i = 0; i < arenas; i++) {
                int x = i * 96;
                run(server, "forceload add " + (x - 25) + " -25 " + (x + 24) + " 24");
            }
            run(server, "gamerule advance_time false");
            run(server, "gamerule doDaylightCycle false");
            run(server, "tick sprint 365d");
            // Give the force-loaded arena chunks time to generate: fights started on tick one never made contact.
            for (Slot slot : slots) {
                slot.freeAt = server.getTickCount() + 600;
            }
            started = true;
        });
        ServerTickEvents.END_SERVER_TICK.register(TestHarness::tick);
    }

    private static Side side(String spec) {
        int count = 1;
        int digits = 0;
        while (digits < spec.length() && Character.isDigit(spec.charAt(digits))) digits++;
        if (digits > 0) {
            count = Integer.parseInt(spec.substring(0, digits));
            spec = spec.substring(digits);
        }
        String[] parts = spec.split("\\+");
        String id = parts[0];
        String prefix = id.startsWith("L") || id.startsWith("X") ? id.substring(0, 1) : "N";
        java.util.Set<String> flags = new java.util.TreeSet<>(java.util.Arrays.asList(parts).subList(1, parts.length));
        return new Side(Tier.byId(prefix.equals("N") ? id : id.substring(1)).orElseThrow(), prefix, flags, count);
    }

    private static void tick(MinecraftServer server) {
        if (!started) {
            return;
        }
        BotManager manager = BotManager.get();
        int now = server.getTickCount();
        boolean busy = false;
        for (int i = 0; i < slots.length; i++) {
            Slot slot = slots[i];
            int x = i * 96;
            if (slot.fight != null) {
                busy = true;
                FakePlayer a = manager.player(slot.nameA);
                FakePlayer b = manager.player(slot.nameB);
                boolean aliveA = slot.sideA.stream().map(manager::player).anyMatch(p -> p != null && p.isAlive());
                boolean aliveB = slot.sideB.stream().map(manager::player).anyMatch(p -> p != null && p.isAlive());
                boolean timeout = now - slot.started > TIMEOUT;
                if (aliveA && aliveB && a != null && b != null && System.getenv("CARPETF_DEBUG") != null && (now - slot.started) % 200 == 100) {
                    for (FakePlayer p : new FakePlayer[] {a, b}) {
                        CarpetF.LOGGER.info("STATE slot {} {} at {} yaw {} pitch {} hp {} main {} off {} using {} ground {}", i,
                            p.getGameProfile().name(), p.position(), p.getYRot(), p.getXRot(), p.getHealth(),
                            p.getMainHandItem(), p.getOffhandItem(), p.isUsingItem(), p.onGround());
                    }
                }
                if (aliveA && aliveB && !timeout) {
                    continue;
                }
                long[] r = RESULTS.get(key(slot.fight));
                String winner;
                if (aliveA && !aliveB) {
                    r[0]++;
                    winner = slot.fight.a().id();
                } else if (aliveB && !aliveA) {
                    r[1]++;
                    winner = slot.fight.b().id();
                } else {
                    r[2]++;
                    winner = "draw";
                }
                int ticks = now - slot.started;
                double dmgA = slot.sideA.stream().mapToDouble(n -> DAMAGE.getOrDefault(n, 0.0)).sum();
                double dmgB = slot.sideB.stream().mapToDouble(n -> DAMAGE.getOrDefault(n, 0.0)).sum();
                r[3] += ticks;
                r[4]++;
                r[5] += Math.round(dmgA * 10);
                r[6] += Math.round(dmgB * 10);
                CarpetF.LOGGER.info(String.format(Locale.ROOT, "FIGHT %s: %s vs %s -> %s in %ds, damage %.0f / %.0f",
                    slot.fight.kit(), slot.fight.a().id(), slot.fight.b().id(), winner, ticks / 20, dmgA, dmgB));
                for (String n : slot.sideA) { DAMAGE.remove(n); manager.remove(n); }
                for (String n : slot.sideB) { DAMAGE.remove(n); manager.remove(n); }
                slot.fight = null;
                slot.freeAt = now + 10;
                run(server, "fill " + (x - 25) + " -60 -25 " + (x + 24) + " -53 24 air");
                run(server, "fill " + (x - 25) + " -52 -25 " + (x + 24) + " -40 24 air");
                run(server, "fill " + (x - 25) + " -64 -25 " + (x + 24) + " -64 24 bedrock");
                run(server, "fill " + (x - 25) + " -63 -25 " + (x + 24) + " -62 24 dirt");
                run(server, "fill " + (x - 25) + " -61 -25 " + (x + 24) + " -61 24 grass_block");
                run(server, "kill @e[type=!player]");
                continue;
            }
            if (now < slot.freeAt || QUEUE.isEmpty()) {
                busy |= !QUEUE.isEmpty();
                continue;
            }
            busy = true;
            Fight fight = QUEUE.poll();
            String kitName = fight.kit().replace("+lava", "").replace("+void", "");
            Kit kit = kitName.endsWith("+mace")
                ? KitRegistry.withMace(KitRegistry.find(kitName.replace("+mace", "")).orElseThrow())
                : KitRegistry.find(kitName).orElseThrow();
            if (fight.kit().contains("+lava") || fight.kit().contains("+void")) {
                // The island: x-6..x+6, z-6..6 (both spawns on it), then the moat out to 11 blocks.
                boolean lava = fight.kit().contains("+lava");
                run(server, "fill " + (x - 11) + (lava ? " -62 " : " -64 ") + "-11 " + (x + 11) + " -61 11 " + (lava ? "lava" : "air"));
                run(server, "fill " + (x - 6) + " -64 -6 " + (x + 6) + " -64 6 bedrock");
                run(server, "fill " + (x - 6) + " -63 -6 " + (x + 6) + " -62 6 dirt");
                run(server, "fill " + (x - 6) + " -61 -6 " + (x + 6) + " -61 6 grass_block");
            }
            slot.fight = fight;
            ++counter;
            // Legacy bots must be named L...; the other side never starts with L.
            boolean flip = counter % 2 == 0;
            slot.nameA = fight.a().prefix() + "a" + fight.a().tier().id() + "_" + counter;
            slot.nameB = fight.b().prefix() + "b" + fight.b().tier().id() + "_" + counter;
            slot.started = now;
            if (counter <= Integer.parseInt(System.getenv().getOrDefault("CARPETF_TRACE_FIGHTS", "0"))) {
                carpetf.bot.DebugLog.TRACED.add(slot.nameA);
                carpetf.bot.DebugLog.TRACED.add(slot.nameB);
            }
            carpetf.bot.Experiments.FLAGS.put(slot.nameA, fight.a().flags());
            carpetf.bot.Experiments.FLAGS.put(slot.nameB, fight.b().flags());
            BotSettings base = BotSettings.defaults().withKit(kit).withMode(BotMode.FIGHT).withRespawn(false);
            // Mirrored, seeded personalities: fights 2k and 2k+1 of a pairing use the same two, swapped.
            int n = FIGHT_NUMBER.merge(key(fight), 1, Integer::sum) - 1;
            java.util.Random rolls = new java.util.Random(SEED * 31 + key(fight).hashCode() * 17L + n / 2);
            carpetf.bot.Personality p1 = new carpetf.bot.Personality(rolls.nextInt(6), rolls.nextInt(6), rolls.nextInt(6));
            carpetf.bot.Personality p2 = new carpetf.bot.Personality(rolls.nextInt(6), rolls.nextInt(6), rolls.nextInt(6));
            carpetf.bot.Personality personaA = n % 2 == 0 ? p1 : p2, personaB = n % 2 == 0 ? p2 : p1;
            double ax = flip ? x + 4.5 : x - 3.5;
            double bx = flip ? x - 3.5 : x + 4.5;
            slot.sideA.clear();
            slot.sideB.clear();
            if (fight.a().count() == 1 && fight.b().count() == 1) {
                slot.sideA.add(slot.nameA);
                slot.sideB.add(slot.nameB);
                manager.spawn(slot.nameA, base.withTier(fight.a().tier()).withTarget(slot.nameB).withPersonality(personaA),
                    new SpawnPoint(server.overworld(), new Vec3(ax, -60, 0.5), flip ? 90f : -90f, 0));
                manager.spawn(slot.nameB, base.withTier(fight.b().tier()).withTarget(slot.nameA).withPersonality(personaB),
                    new SpawnPoint(server.overworld(), new Vec3(bx, -60, 0.5), flip ? -90f : 90f, 0));
                champion(manager, fight.a(), slot.nameA, fight.b());
                champion(manager, fight.b(), slot.nameB, fight.a());
            } else {
                // Uneven sides: a lone bot fights whoever is near (FFA), a group all target the lone bot. Groups
                // stand two blocks apart along z.
                spawnSide(manager, base, fight.a(), slot.nameA, slot.sideA, fight.b().count() == 1 ? slot.nameB : null, server, ax, flip ? 90f : -90f);
                spawnSide(manager, base, fight.b(), slot.nameB, slot.sideB, fight.a().count() == 1 ? slot.nameA : null, server, bx, flip ? -90f : 90f);
                for (String member : slot.sideA) champion(manager, fight.a(), member, fight.b());
                for (String member : slot.sideB) champion(manager, fight.b(), member, fight.a());
            }
        }
        if (!busy && QUEUE.isEmpty()) {
            started = false;
            for (Map.Entry<String, long[]> e : RESULTS.entrySet()) {
                long[] r = e.getValue();
                // Score with draws as half a win, and a 95% Wilson interval for it.
                double nFights = Math.max(1, r[0] + r[1] + r[2]);
                double score = (r[0] + 0.5 * r[2]) / nFights;
                double z = 1.96, den = 1 + z * z / nFights;
                double mid = (score + z * z / (2 * nFights)) / den;
                double half = z * Math.sqrt(score * (1 - score) / nFights + z * z / (4 * nFights * nFights)) / den;
                CarpetF.LOGGER.info(String.format(Locale.ROOT,
                    "RESULT %-28s first %3d / second %3d / draw %3d   score %3.0f%% [%2.0f-%3.0f]   avg %4ds   avg dmg %.1f / %.1f",
                    e.getKey(), r[0], r[1], r[2], score * 100, (mid - half) * 100, (mid + half) * 100,
                    r[4] == 0 ? 0 : r[3] / r[4] / 20,
                    r[4] == 0 ? 0 : r[5] / 10.0 / r[4], r[4] == 0 ? 0 : r[6] / 10.0 / r[4]));
            }
            carpetf.bot.Experiments.COUNTS.forEach((k, v) -> CarpetF.LOGGER.info("COUNT {} = {}", k, v));
            SELF.forEach((k, v) -> CarpetF.LOGGER.info("SELF DAMAGE {} = {}", k, Math.round(v)));
            CarpetF.LOGGER.info("TOURNAMENT DONE");
            server.halt(false);
        }
    }

    private static void champion(BotManager manager, Side side, String name, Side other) {
        for (String flag : side.flags()) {
            if (!flag.equals("champion") && !flag.startsWith("champion_")) continue;
            FakePlayer bot = manager.player(name);
            if (bot == null) return;
            String[] n = flag.split("_");
            carpetf.bot.Champion.Form form = n.length < 8 ? carpetf.bot.Champion.RAID : new carpetf.bot.Champion.Form(
                Double.parseDouble(n[1]), Double.parseDouble(n[2]), Double.parseDouble(n[3]), Double.parseDouble(n[4]),
                Double.parseDouble(n[5]), Integer.parseInt(n[6]), Integer.parseInt(n[7]));
            carpetf.bot.Champion.empower(bot, other.count(), form);
        }
    }

    private static void spawnSide(BotManager manager, BotSettings base, Side side, String name, java.util.List<String> names,
                                  @org.jspecify.annotations.Nullable String loneEnemy, MinecraftServer server, double x, float yaw) {
        for (int i = 0; i < side.count(); i++) {
            String n = i == 0 ? name : name + "_" + i;
            names.add(n);
            carpetf.bot.Experiments.FLAGS.put(n, side.flags());
            BotSettings settings = base.withTier(side.tier());
            settings = side.count() == 1 ? settings.withMode(BotMode.FFA) : settings.withTarget(loneEnemy);
            double z = 0.5 + (i - (side.count() - 1) / 2.0) * 2;
            manager.spawn(n, settings, new SpawnPoint(server.overworld(), new Vec3(x, -60, z), yaw, 0));
        }
    }

    private static String key(Fight fight) {
        return fight.kit() + " " + fight.a().id() + " vs " + fight.b().id();
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }
}
