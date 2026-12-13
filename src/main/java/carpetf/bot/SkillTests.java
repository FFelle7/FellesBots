package carpetf.bot;

import carpetf.CarpetF;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * TEST ONLY ({@code CARPETF_SKILLS=1}): single decisions, checked per tier instead of whole fights (1.1.4). Each
 * scenario sets the scene with a bot ("Hero") and a scripted opponent ("Dummy", idle: it only does what the script
 * makes it do), repeats it {@link #REPEATS} times per tier, and prints {@code SKILLTEST <scenario> <tier> <n>/<m>}.
 * <ul>
 *   <li>unsafe-heal: Hero just under its heal threshold, Dummy 2.5 blocks away facing it with a sword. Share of trials
 *       it started eating unprotected within 2 s (eating inside its own web bubble doesn't count).</li>
 *   <li>heal-opening: Hero a little above its heal threshold, Dummy 4.6 blocks away swinging at air every 12 ticks.
 *       Share of trials it used the opening to eat. (An opponent who eats is punished instead: that wins.)</li>
 * </ul>
 */
public final class SkillTests {
    private static final int X = 7000, Z = 7000, Y = 200;
    private static final int REPEATS = 12;
    private static final Tier[] TIERS = {Tier.T5, Tier.T4, Tier.T3, Tier.T2, Tier.T1, Tier.BOSS};
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static int wait;
    private static int trial;

    private record Step(int delay, Runnable action) {
    }

    private SkillTests() {
    }

    public static void install() {
        if (System.getenv("CARPETF_SKILLS") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            run(server, "forceload add 6980 6980 7020 7020");
            plan(server);
            wait = 200;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (STEPS.isEmpty() || --wait > 0) return;
            Step step = STEPS.poll();
            try {
                step.action().run();
            } catch (RuntimeException e) {
                CarpetF.LOGGER.error("SKILLTEST step failed", e);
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

    private static Kit kit() {
        return KitRegistry.find("dia-v2").orElse(KitRegistry.defaultKit());
    }

    private static void plan(MinecraftServer server) {
        ServerLevel level = server.overworld();
        then(1, () -> {
            for (int x = -12; x <= 12; x++) {
                for (int z = -12; z <= 12; z++) {
                    level.setBlockAndUpdate(new BlockPos(X + x, Y - 1, Z + z), Blocks.STONE.defaultBlockState());
                    for (int y = Y; y < Y + 6; y++) level.setBlockAndUpdate(new BlockPos(X + x, y, Z + z), Blocks.AIR.defaultBlockState());
                }
            }
        });
        for (Tier tier : TIERS) scenario(level, "unsafe-heal", tier, 2.5, 7f, false);
        for (Tier tier : TIERS) scenario(level, "heal-opening", tier, 4.6, -1f, true);
        then(1, () -> {
            CarpetF.LOGGER.info("SKILLTEST DONE");
            server.halt(false);
        });
    }

    private static final int[] hits = new int[1];

    /**
     * @param health Hero's health (negative: its heal threshold plus 2.5, i.e. just above it)
     * @param dummyEats whether the Dummy eats a golden apple the whole time
     */
    private static void scenario(ServerLevel level, String name, Tier tier, double gap, float health, boolean dummyEats) {
        then(1, () -> hits[0] = 0);
        for (int i = 0; i < REPEATS; i++) {
            int[] start = new int[1];
            then(5, () -> {
                trial++;
                BotManager manager = BotManager.get();
                String hero = "Hero" + trial, dummy = "Dummy" + trial;
                manager.spawn(dummy, BotSettings.defaults().withKit(kit()).withMode(BotMode.IDLE).withInvincible(true).withRespawn(false),
                    new SpawnPoint(level, new Vec3(X + 0.5 + gap, Y, Z + 0.5), 90, 0));
                manager.spawn(hero, BotSettings.defaults().withKit(kit()).withTier(tier).withTarget(dummy).withRespawn(false),
                    new SpawnPoint(level, new Vec3(X + 0.5, Y, Z + 0.5), -90, 0));
                FakePlayer h = manager.player(hero);
                if (System.getenv("CARPETF_SKILLS_TRACE") != null) DebugLog.TRACED.add(hero);
                // Just under its own heal threshold (but above the always-heal 6), or just above it for the opening.
                h.setHealth(health > 0 ? Math.max(6.5f, h.skill().healBelow - 1) : Math.min(19, h.skill().healBelow + 2.5f));
                start[0] = level.getServer().getTickCount();
            });
            for (int t = 0; t < 40; t++) {
                then(1, () -> {
                    FakePlayer h = BotManager.get().player("Hero" + trial);
                    FakePlayer d = BotManager.get().player("Dummy" + trial);
                    if (h == null || d == null) return;
                    // The opening: it swings at air from out of reach every 12 ticks (its sword is then empty).
                    if (dummyEats && level.getServer().getTickCount() % 12 == 0) {
                        d.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
                    }
                    // Keep the dummy in place, facing the hero, sword up.
                    d.teleportTo(level, h.getX() + gap, Y, h.getZ(), java.util.Set.of(), 90, 0, true);
                    d.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
                    // Eating inside its own web bubble is protected (WEB_BUBBLE), not an unsafe heal.
                    boolean bubbled = BotWorld.touchingWeb(h) != null;
                    // Counted where the apple was started (the script snaps the dummy back next to it afterwards; a bot that
                    // first backed off and then ate with room did the right thing).
                    boolean started = h.isUsingItem() && h.getTicksUsingItem() <= 1;
                    boolean inReach = dummyEats || h.distanceTo(d) < 3.5;
                    if (started && inReach && ItemKinds.isGoldenApple(h.getUseItem()) && !bubbled && !Boolean.TRUE.equals(ATE.get(trial))) {
                        ATE.put(trial, true);
                        hits[0]++;
                    }
                });
            }
            then(1, () -> {
                BotManager.get().remove("Hero" + trial);
                BotManager.get().remove("Dummy" + trial);
            });
        }
        then(1, () -> CarpetF.LOGGER.info(String.format(Locale.ROOT, "SKILLTEST %s %s ate %d/%d", name, tier.id(), hits[0], REPEATS)));
    }

    private static final java.util.Map<Integer, Boolean> ATE = new java.util.HashMap<>();
}
