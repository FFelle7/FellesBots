package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Getting to a target it can't walk to: pillaring up to someone on a tower, digging through walls (or a
 * staircase up when the target is higher), and walking around what it can't dig.
 */
final class Tactics {
    /** Ticks of making no progress before the bot digs or walks around. */
    private static final int STUCK_TICKS = 10;
    private static final int MAX_PILLAR = 10;
    /** Only pillar to someone nearly straight above, like on a tower; anyone else it can walk to. */
    private static final double PILLAR_REACH = 2;
    /** Blocks slower than this to break (e.g. obsidian by hand) are walked around instead. */
    private static final float MIN_DIG_PROGRESS = 1f / 300;

    private final BotBrain brain;
    private final FakePlayer bot;

    Tactics(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
    }

    /** @return true if the bot started pillaring, digging or walking around */
    boolean reach(ServerPlayer target, Skill skill, int stuckTicks) {
        boolean relentless = brain.relentless();
        // A target up on a ledge or tower: a wind charge at its feet gets it up there in one go.
        if (bot.onGround() && target.getY() - bot.getY() >= 2.5 && brain.flatDistance(target) <= 7
            && (relentless || skill.knows(Technique.JUMP_LAUNCH)) && skill.knows(Technique.WIND_CHARGE)
            && brain.ready("wind jump") && brain.hands.onHotbar(ItemKinds.WIND_CHARGE)
            && !bot.getCooldowns().isOnCooldown(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WIND_CHARGE))) {
            brain.cooldown("wind jump", skill.cooldown(40));
            brain.start(new WindJump(brain, target));
            return true;
        }
        if (stuckTicks < (relentless ? 4 : STUCK_TICKS) || !bot.onGround()) {
            return false;
        }
        if (skill.knows(Technique.PILLAR) && target.getY() - bot.getY() >= 2.5
            && brain.flatDistance(target) <= (relentless ? PILLAR_REACH * 2 : PILLAR_REACH)
            && brain.ready("pillar") && brain.hands.ready(ItemKinds::isBuildingBlock)) {
            brain.cooldown("pillar", skill.cooldown(100));
            brain.start(new Pillar(brain, target));
            return true;
        }
        BlockPos dig = skill.knows(Technique.DIG) ? digTowards(target) : null;
        if (dig != null) {
            brain.start(new MineBlock(brain, dig));
            return true;
        }
        if (brain.ready("detour")) {
            brain.cooldown("detour", 60);
            brain.start(new Detour(brain, openSide(target)));
            return true;
        }
        return false;
    }

    /**
     * The next block to dig toward the target: straight ahead first, then to either side. Going up it clears
     * headroom and the space above the next step, so the bot can jump up a staircase.
     */
    private @Nullable BlockPos digTowards(ServerPlayer target) {
        return digTowards(target.position());
    }

    /** The next block to dig toward a spot (out of a hole or through a wall, e.g. to get inside the border). */
    boolean mayDig(BlockPos pos) {
        return diggable(bot.level(), pos);
    }

    @Nullable BlockPos digTowards(net.minecraft.world.phys.Vec3 goal) {
        Level level = bot.level();
        BlockPos feet = bot.blockPosition();
        Direction toward = Direction.getApproximateNearest(goal.x - bot.getX(), 0, goal.z - bot.getZ());
        boolean up = goal.y - bot.getY() >= 1;
        for (Direction dir : new Direction[] {toward, toward.getClockWise(), toward.getCounterClockWise()}) {
            BlockPos ahead = feet.relative(dir);
            BlockPos[] path = up ? new BlockPos[] {feet.above(2), ahead.above(2), ahead.above()}
                : new BlockPos[] {ahead.above(), ahead};
            for (BlockPos pos : path) {
                if (diggable(level, pos)) {
                    return pos;
                }
            }
        }
        return null;
    }

    private boolean diggable(Level level, BlockPos pos) {
        return BotWorld.blocksMovement(level, pos) && bot.isWithinBlockInteractionRange(pos, 0)
            && level.getBlockState(pos).getDestroyProgress(bot, level, pos) >= MIN_DIG_PROGRESS;
    }

    /** Looks down, then jumps and places a block under its feet at the top of each jump, until level with the target. */
    private static final class Pillar implements BotAction {
        private final BotBrain brain;
        private final ServerPlayer target;
        private int placed;
        private int ticks;

        Pillar(BotBrain brain, ServerPlayer target) {
            this.brain = brain;
            this.target = target;
        }

        @Override
        public boolean tick() {
            FakePlayer bot = brain.bot;
            Level level = bot.level();
            BlockPos feet = bot.blockPosition();
            if (++ticks > 200 || placed >= MAX_PILLAR || !target.isAlive() || target.getY() - bot.getY() < 1
                || BotWorld.blocksMovement(level, feet.above(2)) || !brain.hands.onHotbar(ItemKinds::isBuildingBlock)) {
                return false;
            }
            boolean down = brain.aim.lookDown(bot.skill());
            boolean holding = brain.hands.hold(ItemKinds::isBuildingBlock);
            if (!down || !holding) {
                return true;
            }
            if (bot.onGround()) {
                bot.setJumping(true);
                return true;
            }
            BlockPos below = feet.below();
            if (BotWorld.isFree(level, below) && bot.getY() >= below.getY() + 1 && brain.hands.placeAt(below)) {
                placed++;
            }
            return true;
        }
    }

    /**
     * Which way around the wall: the side with more open ground (feet and head free) along it, so it doesn't walk along
     * the wall into a corner. @return true for left
     */
    private boolean openSide(ServerPlayer target) {
        Level level = bot.level();
        Direction toward = Direction.getApproximateNearest(target.getX() - bot.getX(), 0, target.getZ() - bot.getZ());
        int left = openRun(level, toward.getCounterClockWise(), toward);
        int right = openRun(level, toward.getClockWise(), toward);
        return left == right ? brain.random.nextBoolean() : left > right;
    }

    /** Blocks it can walk sideways before hitting something, plus a bonus where the way toward the target opens up. */
    private int openRun(Level level, Direction side, Direction toward) {
        BlockPos pos = bot.blockPosition();
        int score = 0;
        for (int i = 1; i <= 6; i++) {
            pos = pos.relative(side);
            if (BotWorld.blocksMovement(level, pos) || BotWorld.blocksMovement(level, pos.above())) {
                break;
            }
            score++;
            BlockPos ahead = pos.relative(toward);
            if (!BotWorld.blocksMovement(level, ahead) && !BotWorld.blocksMovement(level, ahead.above())) {
                return score + 10;
            }
        }
        return score;
    }

    /** A wind charge at its own feet, a jump as it goes off, then sprinting through the air onto the target's ledge. */
    private static final class WindJump implements BotAction {
        private final BotBrain brain;
        private final ServerPlayer target;
        private int ticks;
        private int thrownAt = -1;

        WindJump(BotBrain brain, ServerPlayer target) {
            this.brain = brain;
            this.target = target;
        }

        @Override
        public boolean tick() {
            FakePlayer bot = brain.bot;
            Skill skill = bot.skill();
            if (++ticks > 40 || !target.isAlive()) {
                return false;
            }
            if (thrownAt < 0) {
                if (!bot.onGround()) {
                    return false;
                }
                boolean ready = brain.hands.hold(ItemKinds.WIND_CHARGE);
                brain.aim.lookDown(skill);
                if (ready && bot.getXRot() >= 75f && brain.hands.use()) {
                    thrownAt = ticks;
                }
                return true;
            }
            int since = ticks - thrownAt;
            if (since == 1 && bot.onGround()) {
                bot.setJumping(true);
            }
            brain.aim.turnTo(brain.hands.yawTo(target.position()), 0, skill);
            bot.zza = 1f;
            bot.setSprinting(true);
            return since < 25 && !(since > 3 && bot.onGround());
        }
    }

    /** Nothing to dig (obsidian without a pickaxe, a crowd of bots): walks sideways for a bit to get around it. */
    private static final class Detour implements BotAction {
        private static final int TICKS = 30;
        private final BotBrain brain;
        private final float side;
        private int ticks;

        Detour(BotBrain brain, boolean left) {
            this.brain = brain;
            this.side = left ? 1f : -1f;
        }

        @Override
        public boolean tick() {
            FakePlayer bot = brain.bot;
            ServerPlayer target = brain.target();
            if (++ticks > TICKS || target == null) {
                return false;
            }
            brain.aim.turnTo(brain.hands.yawTo(target.position()), 0, bot.skill());
            bot.xxa = side;
            bot.zza = 0.5f;
            bot.setJumping(bot.horizontalCollision && bot.onGround());
            return true;
        }
    }
}
