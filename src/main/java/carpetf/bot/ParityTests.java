package carpetf.bot;

import carpetf.CarpetF;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/**
 * TEST ONLY ({@code CARPETF_PARITY=1}): in a real fight of 120 bots with mobs around, asks the game's own loops and
 * {@link PlayerGrid} the same questions and compares who they name. Between questions bots are teleported, turned into
 * spectators, removed and added within one tick. Prints one {@code PARITY} line and stops the server.
 */
public final class ParityTests {
    private static final int BOTS = 120, FIRST_TICK = 260, LAST_TICK = 560;
    private static final Random RANDOM = new Random(20261222);
    private static int asked, answered, wrong, extra;

    private ParityTests() {
    }

    public static void install() {
        if (System.getenv("CARPETF_PARITY") != null) ServerTickEvents.END_SERVER_TICK.register(ParityTests::tick);
    }

    private static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        ServerLevel level = server.overworld();
        if (now >= 40 && now < 40 + BOTS) spawn(level, "Same" + (now - 40));
        if (now < FIRST_TICK) return;
        List<Mob> mobs = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) if (entity instanceof Mob mob) mobs.add(mob);
        for (int round = 0; round < 6; round++) {
            disturb(level, round);
            for (int i = 0; i < 60; i++) compare(level, mobs);
        }
        if (now < LAST_TICK) return;
        CarpetF.LOGGER.info("PARITY {}: {} questions, {} with an answer, {} different, {} mobs, {} players", wrong == 0 && answered > 1000
            ? "PASS" : "FAIL", asked, answered, wrong, mobs.size(), level.players().size());
        server.halt(false);
    }

    private static void spawn(ServerLevel level, String name) {
        BotSettings settings = BotSettings.defaults().withKit(KitRegistry.defaultKit()).withMode(BotMode.FFA).withRespawn(true);
        BotManager.get().spawn(name, settings, new SpawnPoint(level, spot(level, 60), 0, 0));
    }

    private static net.minecraft.world.phys.Vec3 spot(ServerLevel level, double size) {
        double x = (RANDOM.nextDouble() * 2 - 1) * size, z = (RANDOM.nextDouble() * 2 - 1) * size;
        level.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        return new net.minecraft.world.phys.Vec3(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)), z);
    }

    /** What can happen to a bot between two questions of the same tick. */
    private static void disturb(ServerLevel level, int round) {
        ServerPlayer p = level.players().get(RANDOM.nextInt(level.players().size()));
        switch (round) {
            case 1 -> p.setPos(spot(level, 90));
            case 2 -> {
                if (p instanceof FakePlayer) p.setGameMode(p.isSpectator() ? GameType.SURVIVAL : GameType.SPECTATOR);
            }
            case 3 -> {
                // One leaves and one joins: the number of players stays the same.
                if (BotManager.get().remove(p.getGameProfile().name())) spawn(level, "New" + extra++);
            }
            case 4 -> p.setItemSlot(EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ZOMBIE_HEAD));
            case 5 -> p.setPosRaw(Math.floor(p.getX() / 16) * 16, p.getY(), Math.floor(p.getZ() / 16) * 16);
            default -> { }
        }
    }

    private static void compare(ServerLevel level, List<Mob> mobs) {
        double x = (RANDOM.nextDouble() * 2 - 1) * 200, z = (RANDOM.nextDouble() * 2 - 1) * 200, y = -60 + RANDOM.nextInt(12);
        double range = new double[] {-1, 4, 8, 32, 128}[RANDOM.nextInt(5)];
        Predicate<Entity> who = RANDOM.nextBoolean() ? EntitySelector.NO_SPECTATORS : EntitySelector.NO_CREATIVE_OR_SPECTATOR;
        same(loop(level, x, y, z, range, who), level.getNearestPlayer(x, y, z, range, who));
        if (mobs.isEmpty()) return;
        Mob mob = mobs.get(RANDOM.nextInt(mobs.size()));
        if (mob.isRemoved()) return;
        TargetingConditions conditions = RANDOM.nextBoolean() ? TargetingConditions.forCombat() : TargetingConditions.forNonCombat();
        if (RANDOM.nextInt(4) != 0) conditions.range(new double[] {1, 6, 10, 16, 40}[RANDOM.nextInt(5)]);
        if (RANDOM.nextBoolean()) conditions.ignoreLineOfSight();
        if (RANDOM.nextInt(4) == 0) conditions.ignoreInvisibilityTesting();
        if (RANDOM.nextInt(4) == 0) conditions.selector((target, in) -> target.getId() % 3 == 0);
        boolean eyes = RANDOM.nextInt(4) != 0;
        double fromX = eyes ? mob.getX() : x, fromY = eyes ? mob.getEyeY() : y, fromZ = eyes ? mob.getZ() : z;
        same(loop(level, conditions, mob, fromX, fromY, fromZ), level.getNearestPlayer(conditions, mob, fromX, fromY, fromZ));
        same(loop(level, conditions, mob, mob.getX(), mob.getY(), mob.getZ()), level.getNearestPlayer(conditions, mob));
    }

    private static void same(@Nullable Player want, @Nullable Player got) {
        asked++;
        if (want != null) answered++;
        if (want != got && wrong++ < 10) CarpetF.LOGGER.error("PARITY the game says {}, the grid says {}", want, got);
    }

    /** EntityGetter.getNearestPlayer, word for word. */
    private static @Nullable Player loop(ServerLevel level, double x, double y, double z, double range, Predicate<Entity> test) {
        double best = -1.0;
        Player result = null;
        for (Player player : level.players()) {
            if (test.test(player)) {
                double dist = player.distanceToSqr(x, y, z);
                if ((range < 0.0 || dist < range * range) && (best == -1.0 || dist < best)) {
                    best = dist;
                    result = player;
                }
            }
        }
        return result;
    }

    /** ServerEntityGetter.getNearestEntity, word for word. */
    private static @Nullable Player loop(ServerLevel level, TargetingConditions conditions, LivingEntity source, double x, double y, double z) {
        double best = -1.0;
        Player result = null;
        for (Player player : level.players()) {
            if (conditions.test(level, source, player)) {
                double dist = player.distanceToSqr(x, y, z);
                if (best == -1.0 || dist < best) {
                    best = dist;
                    result = player;
                }
            }
        }
        return result;
    }
}
