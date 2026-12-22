package carpetf;

import carpetf.bot.BotManager;
import carpetf.bot.BotMode;
import carpetf.bot.BotSettings;
import carpetf.bot.FakePlayer;
import carpetf.bot.SpawnPoint;
import carpetf.zone.Zone;
import carpetf.zone.Zones;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Random;

/**
 * TEST ONLY ({@code CARPETF_ZONES=1}): checks on the dev server that nobody leaves a {@link Zone} by any route a bot
 * can take — walking/knockback, being outside, ender pearls, chorus-style random teleports, breaking or placing
 * outside, explosions against the wall and the protected base, portals — and that a released bot is free again.
 * Prints {@code ZONETEST <name> PASS|FAIL <detail>} lines and {@code ZONETEST DONE pass=n fail=m}, then stops.
 */
final class ZoneTests {
    private static final double CX = 5000.5, CZ = 5000.5;
    private static final int SIZE = 16;
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static int wait;
    private static int pass, fail;
    private static Zone zone;
    private static FakePlayer bot;
    private static ThrownEnderpearl pearl;

    private record Step(int delay, Runnable action) {
    }

    private ZoneTests() {
    }

    static void install() {
        if (System.getenv("CARPETF_ZONES") == null) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            run(server, "forceload add 4960 4960 5040 5040");
            run(server, "gamerule advance_time false");
            plan(server);
            wait = 200;
        });
        ServerTickEvents.END_SERVER_TICK.register(ZoneTests::tick);
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void tick(MinecraftServer server) {
        if (STEPS.isEmpty() || --wait > 0) return;
        Step step = STEPS.poll();
        try {
            step.action().run();
        } catch (RuntimeException e) {
            result("exception", false, e.toString());
            CarpetF.LOGGER.error("ZONETEST step failed", e);
        }
        wait = STEPS.isEmpty() ? 0 : STEPS.peek().delay();
    }

    private static void then(int delay, Runnable action) {
        STEPS.add(new Step(delay, action));
    }

    private static void result(String name, boolean ok, String detail) {
        if (ok) pass++; else fail++;
        CarpetF.LOGGER.info("ZONETEST {} {} {}", name, ok ? "PASS" : "FAIL", detail);
    }

    private static boolean inside(double x, double z) {
        // The wall players collide with: vanilla rounds the border's box out to whole blocks (1.1.2, Zone.insideWall).
        return x >= Math.floor(CX - SIZE / 2.0) - 0.01 && x <= Math.ceil(CX + SIZE / 2.0) + 0.01
            && z >= Math.floor(CZ - SIZE / 2.0) - 0.01 && z <= Math.ceil(CZ + SIZE / 2.0) + 0.01;
    }

    private static String where() {
        return String.format(Locale.ROOT, "at %.2f %.2f %.2f", bot.getX(), bot.getY(), bot.getZ());
    }

    private static void plan(MinecraftServer server) {
        ServerLevel level = server.overworld();
        then(1, () -> {
            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, 5000, 5000);
            // A clean stone floor and clear air above it, whatever earlier runs left here.
            for (int x = 4970; x <= 5030; x++) {
                for (int z = 4970; z <= 5030; z++) {
                    level.setBlockAndUpdate(new BlockPos(x, ground - 1, z), Blocks.STONE.defaultBlockState());
                    for (int y = ground; y < ground + 8; y++) level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
                }
            }
            zone = new Zone("test", level, CX, CZ, SIZE).protectedBelowY(ground - 1).buildMaxY(ground + 6);
            Zones.register(zone);
            BotSettings settings = BotSettings.defaults().withMode(BotMode.IDLE).withRespawn(false).withInvincible(true);
            BotManager.get().spawn("ZoneBot", settings, new SpawnPoint(level, new Vec3(CX, ground, CZ), -90, 0));
            bot = BotManager.get().player("ZoneBot");
            Zones.assign(bot, zone);
            CarpetF.LOGGER.info("ZONETEST setup ground={} {}", ground, zone);
        });
        // 1. Pushed hard toward the wall for 30 ticks: collides with the zone border.
        for (int i = 0; i < 30; i++) then(1, () -> bot.setDeltaMovement(1.2, 0.2, 0.4));
        then(5, () -> result("knockback", inside(bot.getX(), bot.getZ()), where()));
        // 2. Put outside by a teleport: the clamp brings it back.
        int[] clampsBefore = new int[1];
        then(1, () -> {
            clampsBefore[0] = Zones.clampCount();
            bot.teleportTo(level, CX + 20, bot.getY(), CZ, java.util.Set.of(), 0, 0, true);
        });
        then(3, () -> result("clamp", inside(bot.getX(), bot.getZ()) && Zones.clampCount() > clampsBefore[0], where()));
        // 3. A pearl thrown far outward never lands outside.
        then(5, () -> {
            bot.teleportTo(level, CX, bot.getY(), CZ, java.util.Set.of(), 0, 0, true);
            pearl = new ThrownEnderpearl(level, bot, new ItemStack(Items.ENDER_PEARL));
            pearl.setPos(CX, bot.getEyeY(), CZ);
            pearl.shoot(1, 0.35, 0, 2.5f, 0);
            level.addFreshEntity(pearl);
        });
        then(80, () -> result("pearl", inside(bot.getX(), bot.getZ()) && pearl.isRemoved(),
            where() + " pearl removed=" + pearl.isRemoved()));
        // 4. Random teleports (chorus fruit) aimed outside stay inside.
        then(1, () -> {
            Random random = new Random(7);
            int outside = 0, moved = 0;
            for (int i = 0; i < 200; i++) {
                bot.teleportTo(level, CX, bot.getY(), CZ, java.util.Set.of(), 0, 0, true);
                double x = CX + (random.nextDouble() * 2 - 1) * 24, z = CZ + (random.nextDouble() * 2 - 1) * 24;
                if (bot.randomTeleport(x, bot.getY() + 4, z, false, state -> false)) moved++;
                if (!inside(bot.getX(), bot.getZ())) outside++;
            }
            result("chorus", outside == 0 && moved > 50, "outside=" + outside + " moved=" + moved);
            bot.teleportTo(level, CX, bot.getY(), CZ, java.util.Set.of(), 0, 0, true);
        });
        // 5. Breaking and placing outside (and above the ceiling) is refused; inside works.
        then(2, () -> {
            int y = (int) Math.floor(bot.getY());
            BlockPos outsideBlock = new BlockPos(5010, y, 5000);
            level.setBlockAndUpdate(outsideBlock, Blocks.STONE.defaultBlockState());
            boolean broke = bot.gameMode.destroyBlock(outsideBlock);
            BlockPos insideBlock = new BlockPos(5003, y, 5000);
            level.setBlockAndUpdate(insideBlock, Blocks.STONE.defaultBlockState());
            boolean brokeInside = bot.gameMode.destroyBlock(insideBlock);
            result("break", !broke && level.getBlockState(outsideBlock).is(Blocks.STONE) && brokeInside,
                "outside broke=" + broke + " inside broke=" + brokeInside);
            boolean interactOut = level.mayInteract(bot, new BlockPos(5012, y, 5000));
            boolean interactIn = level.mayInteract(bot, new BlockPos(5002, y, 5000));
            boolean interactHigh = level.mayInteract(bot, new BlockPos(5002, y + 8, 5000));
            result("mayInteract", !interactOut && interactIn && !interactHigh,
                "out=" + interactOut + " in=" + interactIn + " aboveCeiling=" + interactHigh);
            ItemStack stone = new ItemStack(Items.STONE, 8);
            bot.setItemInHand(InteractionHand.MAIN_HAND, stone);
            BlockPos below = new BlockPos(5011, y - 1, 5001);
            InteractionResult out = bot.gameMode.useItemOn(bot, level, stone, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false));
            BlockPos belowIn = new BlockPos(5001, y - 1, 5001);
            InteractionResult in = bot.gameMode.useItemOn(bot, level, stone, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(belowIn).add(0, 0.5, 0), Direction.UP, belowIn, false));
            result("place", level.getBlockState(below.above()).isAir() && level.getBlockState(belowIn.above()).is(Blocks.STONE),
                "outside=" + out + " inside=" + in);
        });
        // 6. A big explosion against the wall leaves everything outside, and the protected base, untouched.
        then(2, () -> {
            int y = (int) Math.floor(bot.getY());
            for (int dy = 0; dy < 3; dy++) {
                for (int dz = -2; dz <= 2; dz++) level.setBlockAndUpdate(new BlockPos(5009, y + dy, 5000 + dz), Blocks.STONE.defaultBlockState());
            }
            BlockPos base = new BlockPos(5007, y - 2, 5000);
            var baseBefore = level.getBlockState(base);
            BlockPos surface = new BlockPos(5007, y - 1, 5001);
            level.explode(null, 5007.5, y, 5000.5, 6f, Level.ExplosionInteraction.TNT);
            boolean wallKept = true;
            for (int dy = 0; dy < 3; dy++) {
                for (int dz = -2; dz <= 2; dz++) wallKept &= level.getBlockState(new BlockPos(5009, y + dy, 5000 + dz)).is(Blocks.STONE);
            }
            result("explosion", wallKept && level.getBlockState(base) == baseBefore && level.getBlockState(surface).isAir(),
                "wall kept=" + wallKept + " base kept=" + (level.getBlockState(base) == baseBefore)
                    + " inside surface broken=" + level.getBlockState(surface).isAir());
        });
        // 6b. The same blast from just outside the arena: what is inside stays, what is outside goes.
        then(2, () -> {
            int y = (int) Math.floor(bot.getY());
            BlockPos wallBase = new BlockPos(5007, y - 2, 4994), open = new BlockPos(5011, y, 4994);
            // Nothing in the way, so only the rules keep the base.
            level.setBlockAndUpdate(wallBase, Blocks.DIRT.defaultBlockState());
            for (int x = 5007; x <= 5009; x++) level.setBlockAndUpdate(new BlockPos(x, y - 1, 4994), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(open, Blocks.DIRT.defaultBlockState());
            var baseBefore = level.getBlockState(wallBase);
            boolean protectedBase = !zone.mayExplode(wallBase);
            level.explode(null, 5009.5, y - 0.5, 4994.5, 6f, Level.ExplosionInteraction.TNT);
            result("explosion-from-outside", level.getBlockState(wallBase) == baseBefore && level.getBlockState(open).isAir(),
                "base protected=" + protectedBase + " kept=" + (level.getBlockState(wallBase) == baseBefore) + " outside block broken=" + level.getBlockState(open).isAir());
        });
        // 7. No portals while zoned.
        then(1, () -> result("portal", !bot.canUsePortal(false), "canUsePortal=" + bot.canUsePortal(false)));
        // 8. Released: free to leave again.
        then(1, () -> {
            Zones.release(bot);
            bot.teleportTo(level, CX + 20, bot.getY() + 2, CZ, java.util.Set.of(), 0, 0, true);
        });
        then(5, () -> result("release", !inside(bot.getX(), bot.getZ()), where()));
        then(1, () -> {
            Zones.unregister(zone);
            BotManager.get().remove("ZoneBot");
            CarpetF.LOGGER.info("ZONETEST DONE pass={} fail={}", pass, fail);
            server.halt(false);
        });
    }
}
