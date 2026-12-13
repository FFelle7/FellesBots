package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

import static carpetf.bot.ItemKinds.ANCHOR;
import static carpetf.bot.ItemKinds.END_CRYSTAL;
import static carpetf.bot.ItemKinds.GLOWSTONE;
import static carpetf.bot.ItemKinds.OBSIDIAN;

/**
 * Crystal PvP: end crystals on obsidian and charged respawn anchors, placed and set off with ordinary clicks. A bot
 * picks the spot that hurts the target most for what it costs itself, judging by distance and cover as a player would.
 * Better tiers weigh their own damage more carefully, pick the best spot and chain clicks faster.
 *
 * <p>Bots only blow things up where a {@link BlockJournal} puts the terrain back afterwards, i.e. inside duels, FFAs,
 * royales and other matches, so a bot spawned loose in the world never craters it.
 */
final class Explosives {
    private static final float CRYSTAL_POWER = 6f;
    private static final float ANCHOR_POWER = 5f;
    private static final double MAX_TARGET_DIST = 6.5;
    /** Raw (before armor) damage a blast has to do to the target to be worth the clicks. */
    private static final float WORTH_IT = 18f;
    /** Roughly the share of raw blast damage that gets through netherite with protection. */
    private static final float THROUGH_ARMOR = 0.2f;

    private final BotBrain brain;
    private final FakePlayer bot;
    private final BotHands hands;

    private record Spot(BlockPos pos, float score) {
    }

    Explosives(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
        this.hands = brain.hands;
    }

    /** @return true if it started setting off a crystal or an anchor */
    boolean attack(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.CRYSTAL) || bot.distanceTo(target) > MAX_TARGET_DIST || !brain.ready("blast")
            || !(hands.has(END_CRYSTAL) || hands.has(ANCHOR))
            || !bot.hasLineOfSight(target) || !allowed(target.blockPosition())) {
            return false;
        }
        // A sword hit beats a blast whenever one is on offer: blasting only into openings (out of melee reach, eating,
        // knocked into the air). Tested at T2 against a bot without explosives: blasting whenever it could lost 0-18,
        // openings only is even (1-1, 22 draws).
        boolean opening = !bot.isWithinEntityInteractionRange(target, 0) || (target.isUsingItem() && !target.isBlocking())
            || !target.onGround() && target.getY() - bot.getY() > 1;
        if (!opening) {
            return false;
        }
        if (!Experiments.on(bot, "nocrystal")) {
            EndCrystal standing = standingCrystal(target, skill);
            if (standing != null) {
                start(new Crystal(target, standing.blockPosition().below()), skill, 8);
                return true;
            }
            if (hands.ready(END_CRYSTAL)) {
                Spot spot = best(target, skill, true);
                if (spot != null) {
                    start(new Crystal(target, spot.pos()), skill, 20);
                    return true;
                }
            }
        }
        if (skill.knows(Technique.ANCHOR) && !Experiments.on(bot, "noanchor") && brain.ready("anchor")
            && !RespawnAnchorBlock.canSetSpawn(bot.level(), target.blockPosition())
            && hands.ready(ANCHOR) && hands.ready(GLOWSTONE)) {
            Spot spot = best(target, skill, false);
            if (spot != null) {
                brain.cooldown("anchor", skill.cooldown(100));
                start(new Anchor(target, spot.pos()), skill, 20);
                return true;
            }
        }
        return false;
    }

    private void start(BotAction action, Skill skill, int cooldown) {
        brain.cooldown("blast", skill.cooldown(cooldown));
        brain.start(action);
    }

    private boolean allowed(BlockPos pos) {
        // Test tournaments reset their own arenas.
        return BlockJournal.records(bot.level(), pos) || !Experiments.FLAGS.isEmpty();
    }

    /** A crystal already in reach (anyone's) that's worth hitting. */
    private @Nullable EndCrystal standingCrystal(ServerPlayer target, Skill skill) {
        return bot.level().getEntitiesOfClass(EndCrystal.class, bot.getBoundingBox().inflate(4),
                crystal -> inReach(crystal.getBoundingBox()) && allowed(crystal.blockPosition())
                    && score(crystal.position(), CRYSTAL_POWER, target, skill) > 0)
            .stream().findFirst().orElse(null);
    }

    private boolean inReach(AABB box) {
        double reach = bot.entityInteractionRange();
        return box.distanceToSqr(bot.getEyePosition()) <= reach * reach;
    }

    /** The best (for worse players: a good) block to put a crystal base or an anchor in. */
    private @Nullable Spot best(ServerPlayer target, Skill skill, boolean crystal) {
        Level level = bot.level();
        BlockPos feet = target.blockPosition();
        List<Spot> spots = new ArrayList<>();
        boolean obsidian = crystal && hands.ready(OBSIDIAN);
        for (BlockPos near : BlockPos.betweenClosed(feet.offset(-2, -2, -2), feet.offset(2, 1, 2))) {
            BlockPos pos = near.immutable();
            Vec3 top = Vec3.atBottomCenterOf(pos).add(0, 1, 0);
            if (bot.getEyePosition().distanceTo(top) > BotHands.BLOCK_REACH - 0.2) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            boolean existing = crystal && (state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK));
            if (!existing && ((crystal && !obsidian) || !BotWorld.isFree(level, pos) || !BotWorld.solidTop(level, pos.below())
                || !BotWorld.noEntities(level, pos) || !canSee(Vec3.atBottomCenterOf(pos), pos.below()))) {
                continue;
            }
            Vec3 centre;
            if (crystal) {
                BlockPos above = pos.above();
                if (!level.isEmptyBlock(above)
                    || !level.getEntities((Entity) null, new AABB(above.getX(), above.getY(), above.getZ(),
                        above.getX() + 1, above.getY() + 2, above.getZ() + 1)).isEmpty()
                    || (existing && !canSee(top, pos))) {
                    continue;
                }
                centre = top;
            } else {
                centre = Vec3.atCenterOf(pos);
            }
            float score = score(centre, crystal ? CRYSTAL_POWER : ANCHOR_POWER, target, skill);
            if (score > 0) {
                // Obsidian that's already there saves a step.
                spots.add(new Spot(pos, existing ? score + 6 : score));
            }
        }
        if (spots.isEmpty()) {
            return null;
        }
        spots.sort(Comparator.comparingDouble((Spot s) -> s.score()).reversed());
        int sloppiness = 1 + Math.round(skill.aimError * 4);
        return spots.get(brain.random.nextInt(Math.min(sloppiness, spots.size())));
    }

    /** Nothing between its eyes and the top face of {@code block}. */
    private boolean canSee(Vec3 point, BlockPos block) {
        BlockHitResult hit = bot.level().clip(new ClipContext(bot.getEyePosition(), point.add(0, -0.01, 0),
            ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, bot));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(block);
    }

    /** Positive if setting off a blast there is worth it. */
    private float score(Vec3 centre, float power, ServerPlayer target, Skill skill) {
        float dealt = damage(centre, power, target);
        float taken = damage(centre, power, bot);
        if (dealt < WORTH_IT) {
            return 0;
        }
        float expected = taken * THROUGH_ARMOR;
        float health = bot.getHealth() + bot.getAbsorptionAmount();
        boolean totem = ItemKinds.TOTEM.test(bot.getOffhandItem()) || ItemKinds.TOTEM.test(bot.getMainHandItem());
        // Never a blast that kills it without a totem; careful players keep a margin.
        if (!totem && expected >= health - (skill.level >= 3 ? 4 : 1)) {
            return 0;
        }
        // The trade has to be clearly in its favour: better players accept less of their own blast. Without this limit
        // bots hurt themselves more than their opponent and lost to bots that never used a crystal.
        float limit = Math.max(0.3f, 0.7f - skill.level * 0.08f) + (brain.berserk() ? 0.1f : 0);
        return taken <= dealt * limit ? dealt - taken : 0;
    }

    /** Vanilla explosion damage before armor, from distance and cover. */
    private static float damage(Vec3 centre, float power, ServerPlayer player) {
        double reach = power * 2;
        double dist = Math.sqrt(player.distanceToSqr(centre)) / reach;
        if (dist > 1) {
            return 0;
        }
        double impact = (1 - dist) * ServerExplosion.getSeenPercent(centre, player);
        return impact <= 0 ? 0 : (float) ((impact * impact + impact) / 2 * 7 * reach + 1);
    }

    /** Obsidian if needed, a crystal on it, then a hit. */
    private final class Crystal implements BotAction {
        private static final int MAX_TICKS = 40;
        private final ServerPlayer target;
        private final BlockPos base;
        private int ticks;
        /** The tick the next click is allowed: a player needs a moment between clicks. */
        private int nextClick;

        Crystal(ServerPlayer target, BlockPos base) {
            this.target = target;
            this.base = base.immutable();
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            Level level = bot.level();
            if (++ticks > MAX_TICKS || !target.isAlive()) {
                return false;
            }
            BlockPos above = base.above();
            EndCrystal crystal = level.getEntitiesOfClass(EndCrystal.class, new AABB(above),
                c -> c.blockPosition().equals(above)).stream().findFirst().orElse(null);
            if (crystal != null) {
                return hit(crystal, skill);
            }
            BlockState state = level.getBlockState(base);
            if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) {
                if (!hands.onHotbar(OBSIDIAN) || !BotWorld.isFree(level, base)) {
                    return false;
                }
                boolean ready = hands.hold(OBSIDIAN);
                brain.aim.lookAt(Vec3.atBottomCenterOf(base), skill);
                if (ready && ticks >= nextClick && hands.placeAt(base)) {
                    nextClick = ticks + pause(skill);
                }
                return true;
            }
            if (!hands.onHotbar(END_CRYSTAL)) {
                return false;
            }
            boolean ready = hands.hold(END_CRYSTAL);
            brain.aim.lookAt(Vec3.atBottomCenterOf(base).add(0, 1, 0), skill);
            if (ready && ticks >= nextClick && hands.useOnBlock(base)) {
                nextClick = ticks + pause(skill);
                Experiments.count(bot, "crystal placed");
            }
            return true;
        }

        private boolean hit(EndCrystal crystal, Skill skill) {
            if (!inReach(crystal.getBoundingBox())) {
                return false;
            }
            Vec3 middle = crystal.getBoundingBox().getCenter();
            brain.aim.lookAt(middle.add(0, -0.4, 0), skill);
            Vec3 eye = bot.getEyePosition();
            Vec3 end = eye.add(bot.getLookAngle().scale(bot.entityInteractionRange()));
            boolean onIt = crystal.getBoundingBox().contains(eye) || crystal.getBoundingBox().clip(eye, end).isPresent();
            if (!onIt || ticks < nextClick) {
                return true;
            }
            // Its own health may have changed since it chose the spot.
            if (skill.level >= 2 && score(crystal.position(), CRYSTAL_POWER, target, skill) <= 0) {
                return false;
            }
            bot.attack(crystal);
            hands.swing();
            bot.resetAttackStrengthTicker();
            Experiments.count(bot, "crystal hit");
            return false;
        }
    }

    /** Place the anchor, one glowstone into it, then click it with anything else. */
    private final class Anchor implements BotAction {
        private static final int MAX_TICKS = 50;
        private final ServerPlayer target;
        private final BlockPos pos;
        private int ticks;
        private int nextClick;

        Anchor(ServerPlayer target, BlockPos pos) {
            this.target = target;
            this.pos = pos.immutable();
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            Level level = bot.level();
            if (++ticks > MAX_TICKS || !target.isAlive()) {
                return false;
            }
            BlockState state = level.getBlockState(pos);
            if (!state.is(Blocks.RESPAWN_ANCHOR)) {
                if (!hands.onHotbar(ANCHOR) || !BotWorld.isFree(level, pos)) {
                    return false;
                }
                boolean ready = hands.hold(ANCHOR);
                brain.aim.lookAt(Vec3.atBottomCenterOf(pos), skill);
                if (ready && ticks >= nextClick && hands.placeAt(pos)) {
                    nextClick = ticks + pause(skill);
                }
                return true;
            }
            brain.aim.lookAt(Vec3.atBottomCenterOf(pos).add(0, 0.9, 0), skill);
            if (state.getValue(RespawnAnchorBlock.CHARGE) == 0) {
                if (!hands.onHotbar(GLOWSTONE)) {
                    return false;
                }
                if (hands.hold(GLOWSTONE) && ticks >= nextClick && hands.useOnBlock(pos)) {
                    nextClick = ticks + pause(skill);
                }
                return true;
            }
            // Click with a totem if there's one on the hotbar, as crystal players do, else a weapon.
            Predicate<ItemStack> trigger = hands.onHotbar(ItemKinds.TOTEM) ? ItemKinds.TOTEM
                : hands.onHotbar(ItemKinds::isSword) ? ItemKinds::isSword : s -> !GLOWSTONE.test(s);
            if (hands.hold(trigger) && ticks >= nextClick && hands.useOnBlock(pos)) {
                Experiments.count(bot, "anchor blast");
                return false;
            }
            return true;
        }
    }

    private static int pause(Skill skill) {
        return Math.max(1, skill.reactionTicks - 1);
    }
}
