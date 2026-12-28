package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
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
import static carpetf.bot.ItemKinds.TOTEM;

/**
 * Crystal &amp; Respawn Anchor PvP, scaled strictly by {@link Tier} under vanilla mechanics (real reach, hotbar
 * switches, mouse speed, raycasts, and 10-tick explosion i-frames):
 * <ul>
 *   <li>T5: slow basic obsidian + crystal placement with sloppy positioning and long pauses</li>
 *   <li>T4: adds respawn anchors, better self-damage awareness, faster single-crystal bursts</li>
 *   <li>T3: hit-crystalling (Knockback sword launch into air crystals), feet-cover preference, 2-crystal chains</li>
 *   <li>T2: pre-places crystals during i-frames and pops cleanly, double-hands totems, anchor-to-crystal combos</li>
 *   <li>T1: hijacks enemy crystals, fast hotbar flicks, drops feet cover before risky anchors, 4-crystal chains</li>
 *   <li>T0 / Final Boss: frame-exact 1-tick obsidian/crystal/anchor chains, instant hit-crystal overrides, and
 *       relentless double-pop pressure on exact i-frame expiry</li>
 * </ul>
 */
final class Explosives {
    private static final float CRYSTAL_POWER = 6f;
    private static final float ANCHOR_POWER = 5f;
    private static final double MAX_TARGET_DIST = 7.5;
    /** Minimum post-armor damage (HP) to make a normal crystal/anchor blast worth the clicks. */
    private static final float MIN_NET_DAMAGE = 3.6f;
    private static final float POP_MIN_NET_DAMAGE = 2.0f;
    private static final Direction[] PLACE_ORDER = {
        Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP
    };
    private static final EquipmentSlot[] ARMOR_SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private final BotBrain brain;
    private final FakePlayer bot;
    private final BotHands hands;
    /** Set by {@link #onMeleeHit} so the bot immediately follows a Knockback sword hit with an air crystal. */
    private int hitCrystalUntil = -100;
    private int lastKbSetupAt = -100;
    /** Last tick this bot popped a crystal or anchor, used to avoid wasting the next blast into crystal i-frames. */
    private int lastBlastAt = -100;

    private record Spot(BlockPos pos, float score, float netDealt, float netSelf, boolean existing) {
    }

    Explosives(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
        this.hands = brain.hands;
    }

    /** True if this bot carries end crystals or respawn anchors (i.e. a Crystal PvP kit like {@code vanilla}). */
    boolean activeKit() {
        return hands.has(END_CRYSTAL) || hands.has(ANCHOR);
    }

    /** Called by {@link BotBrain} when a melee hit lands, opening an immediate hit-crystal window. */
    void onMeleeHit(ServerPlayer target) {
        if (activeKit() && bot.skill().knows(Technique.HIT_CRYSTAL)) {
            hitCrystalUntil = bot.tickCount + 18;
            lastKbSetupAt = bot.tickCount;
        }
    }

    /** True when the bot should skip the Boss melee shortcut and let Crystal PvP decide the tick. */
    boolean wantsCrystalPriority(ServerPlayer target, Skill skill) {
        return skill.knows(Technique.CRYSTAL) && activeKit() && !Experiments.on(bot, "nocrystal")
            && bot.distanceTo(target) <= MAX_TARGET_DIST && allowed(target.blockPosition())
            && !wantsKnockbackSetup(target, skill);
    }

    /**
     * T3+ hit-crystal setup: when the opponent is grounded inside melee reach and our Knockback sword is charged,
     * deliver one sprint hit to launch them up and back into the crystal sweet spot instead of trading flat blasts.
     */
    boolean wantsKnockbackSetup(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.HIT_CRYSTAL) || !activeKit() || Experiments.on(bot, "nocrystal")) {
            return false;
        }
        if (bot.tickCount <= hitCrystalUntil || brain.targetJustPopped() || brain.targetUnhanded()) {
            return false;
        }
        if (!target.onGround() || (target.isUsingItem() && !target.isBlocking())) {
            return false;
        }
        if (!bot.isWithinEntityInteractionRange(target, 0) || !bot.hasLineOfSight(target)) {
            return false;
        }
        // Only force a Knockback melee launch on flat ground when no high-damage feet/crater crystal is already on offer.
        int gap = skill.trained(Technique.PERFECT_CRYSTAL) ? 30 : skill.knows(Technique.COUNTER_CRYSTAL) ? 34 : 42;
        if (bot.tickCount - lastKbSetupAt < gap) {
            return false;
        }
        return hands.onHotbar(ItemKinds::isSword) && brain.ticksUntilCharged() <= 1.5f;
    }

    /**
     * T2+ defensive double-handing: hold a hotbar totem when low or facing an enemy holding crystals/anchors nearby
     * so a sudden blast cannot double-pop the bot while its melee weapon isn't needed.
     */
    boolean shouldDoubleHand(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.CHAIN_CRYSTAL) || !activeKit() || !hands.onHotbar(TOTEM)) {
            return false;
        }
        float hp = bot.getHealth() + bot.getAbsorptionAmount();
        boolean offTotem = TOTEM.test(bot.getOffhandItem());
        if (!offTotem) {
            return true;
        }
        ItemStack enemyMain = target.getMainHandItem();
        boolean enemyBlasting = END_CRYSTAL.test(enemyMain) || ANCHOR.test(enemyMain) || GLOWSTONE.test(enemyMain);
        if (hp <= 9.5f) {
            return true;
        }
        return enemyBlasting && hp <= 14f && bot.distanceTo(target) <= 6.5 && !bot.isWithinEntityInteractionRange(target, 0);
    }

    /** @return true if it started setting off a crystal or an anchor */
    boolean attack(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.CRYSTAL) || bot.distanceTo(target) > MAX_TARGET_DIST || !brain.ready("blast")
            || !activeKit() || !allowed(target.blockPosition())) {
            return false;
        }
        // Always check for a standing crystal we can hijack/detonate right now (even if target stepped behind obby).
        if (!Experiments.on(bot, "nocrystal")) {
            EndCrystal standing = standingCrystal(target, skill);
            if (standing != null) {
                start(new Crystal(target, standing.blockPosition().below(), maxChains(skill)), skill, blastCooldown(skill));
                return true;
            }
        }
        if (!bot.hasLineOfSight(target) && bot.distanceTo(target) > 5.0) {
            return false;
        }
        // Let T3+ land a Knockback sprint-hit setup when the opponent is grounded right in front of us and not popped.
        if (wantsKnockbackSetup(target, skill)) {
            return false;
        }

        boolean crystalOk = !Experiments.on(bot, "nocrystal") && hands.ready(END_CRYSTAL);
        boolean anchorOk = skill.knows(Technique.ANCHOR) && !Experiments.on(bot, "noanchor") && brain.ready("anchor")
            && !RespawnAnchorBlock.canSetSpawn(bot.level(), target.blockPosition())
            && hands.ready(ANCHOR) && hands.ready(GLOWSTONE);

        Spot crystalSpot = crystalOk ? best(target, skill, true) : null;
        Spot anchorSpot = anchorOk ? best(target, skill, false) : null;

        // Pick whichever explosive scores better; T2+ opens with anchors on flat ground (lower blast origin + creates craters!).
        boolean flatGround = target.onGround() && bot.blockPosition().getY() == target.blockPosition().getY();
        float anchorBias = preferAnchor(target, skill, flatGround) ? 3.5f : 0f;
        if (crystalSpot != null && (anchorSpot == null || crystalSpot.score() >= anchorSpot.score() + anchorBias)) {
            start(new Crystal(target, crystalSpot.pos(), maxChains(skill)), skill, blastCooldown(skill));
            return true;
        }
        if (anchorSpot != null) {
            brain.cooldown("anchor", anchorCooldown(skill));
            start(new Anchor(target, anchorSpot.pos()), skill, blastCooldown(skill));
            return true;
        }
        return false;
    }

    private boolean preferAnchor(ServerPlayer target, Skill skill, boolean flatGround) {
        if (!skill.knows(Technique.CHAIN_CRYSTAL)) {
            return false;
        }
        if (flatGround && bot.distanceTo(target) <= 4.3) {
            return true;
        }
        return target.onGround() && bot.distanceTo(target) <= 4.3 && (!hands.onHotbar(OBSIDIAN) || brain.random.nextFloat() < 0.25f);
    }

    private void start(BotAction action, Skill skill, int cooldown) {
        brain.cooldown("blast", cooldown);
        brain.start(action);
    }

    boolean allowed(BlockPos pos) {
        return BlockJournal.records(bot.level(), pos) || !Experiments.FLAGS.isEmpty() || BotOptions.explosions();
    }

    /** A crystal already in reach (ours or the opponent's) worth detonating. */
    private @Nullable EndCrystal standingCrystal(ServerPlayer target, Skill skill) {
        EndCrystal best = null;
        float bestScore = 0f;
        for (EndCrystal crystal : bot.level().getEntitiesOfClass(EndCrystal.class, bot.getBoundingBox().inflate(4.8))) {
            if (!inReach(crystal.getBoundingBox()) || !allowed(crystal.blockPosition())) {
                continue;
            }
            if (!canHitCrystal(crystal)) {
                continue;
            }
            float s = score(crystal.position(), CRYSTAL_POWER, target, skill, false, crystal.blockPosition().below());
            // T1+ aggressively hijacks enemy-placed crystals whenever the trade is positive.
            if (s > bestScore && (skill.knows(Technique.COUNTER_CRYSTAL) || s >= 2.5f)) {
                bestScore = s;
                best = crystal;
            }
        }
        return best;
    }

    private boolean inReach(AABB box) {
        double reach = bot.entityInteractionRange();
        return box.distanceToSqr(bot.getEyePosition()) <= reach * reach;
    }

    private boolean canHitCrystal(EndCrystal crystal) {
        Vec3 eye = bot.getEyePosition();
        Vec3 targetPt = crystalAimPoint(crystal);
        if (eye.distanceTo(targetPt) > bot.entityInteractionRange() + 1.0) {
            return false;
        }
        BlockHitResult hit = bot.level().clip(new ClipContext(eye, targetPt, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, bot));
        return hit.getType() == HitResult.Type.MISS
            || hit.getLocation().distanceToSqr(eye) >= targetPt.distanceToSqr(eye) - 0.15;
    }

    private static Vec3 crystalAimPoint(EndCrystal crystal) {
        return crystal.getBoundingBox().getCenter().add(0, -0.15, 0);
    }

    /**
     * Scans around and below the target (including down 4 blocks for air-crystalling launched/floating targets) and
     * returns the highest-value obsidian/crystal or respawn-anchor spot for this tier.
     */
    private @Nullable Spot best(ServerPlayer target, Skill skill, boolean crystal) {
        Level level = bot.level();
        // Predict 1-2 ticks ahead for moving/falling targets at higher tiers.
        Vec3 lead = skill.knows(Technique.HIT_CRYSTAL)
            ? target.position().add(target.getDeltaMovement().scale(skill.predict * 1.5))
            : target.position();
        BlockPos feet = BlockPos.containing(lead);
        List<Spot> spots = new ArrayList<>();
        boolean hasObsidian = crystal && hands.ready(OBSIDIAN);
        int rx = skill.knows(Technique.HIT_CRYSTAL) ? 3 : 2;
        int down = !target.onGround() ? 4 : 2;
        Vec3 eye = bot.getEyePosition();

        for (BlockPos near : BlockPos.betweenClosed(feet.offset(-rx, -down, -rx), feet.offset(rx, 1, rx))) {
            BlockPos pos = near.immutable();
            if (eye.distanceToSqr(Vec3.atCenterOf(pos)) > (BotHands.BLOCK_REACH + 0.6) * (BotHands.BLOCK_REACH + 0.6)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            boolean existing = crystal && (state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK));
            if (existing) {
                if (blockFaceAim(pos) == null) {
                    continue;
                }
            } else {
                if ((crystal && !hasObsidian) || !BotWorld.isFree(level, pos) || !BotWorld.noEntities(level, pos)
                    || placementAim(pos) == null) {
                    continue;
                }
            }
            Vec3 centre;
            if (crystal) {
                BlockPos above = pos.above();
                if (!crystalSpace(level, above)) {
                    continue;
                }
                centre = Vec3.atBottomCenterOf(pos).add(0, 1, 0);
                // Ensure the crystal hitbox sits comfortably inside melee punch reach (with margin for strafing).
                AABB crystalBox = new AABB(above.getX() - 0.5, above.getY(), above.getZ() - 0.5,
                    above.getX() + 1.5, above.getY() + 2.0, above.getZ() + 1.5);
                double safeReach = bot.entityInteractionRange() - 0.25;
                if (crystalBox.distanceToSqr(eye) > safeReach * safeReach) {
                    continue;
                }
            } else {
                centre = Vec3.atCenterOf(pos);
            }
            float power = crystal ? CRYSTAL_POWER : ANCHOR_POWER;
            boolean newObsidianCover = crystal && !existing;
            float netDealt = netDamage(centre, power, target, false, null);
            float netSelf = netDamage(centre, power, bot, newObsidianCover, pos);
            float sc = scoreValues(netDealt, netSelf, target, skill);
            if (sc > 0) {
                // Existing obsidian saves a full placement step and hotbar switch; feet-level cover is gold.
                float bonus = existing ? 3.5f : 0f;
                if (crystal && skill.knows(Technique.HIT_CRYSTAL) && pos.getY() >= bot.blockPosition().getY()
                    && bot.getY() <= pos.getY() + 0.15) {
                    bonus += 1.5f;
                }
                if (!target.onGround() && pos.getY() < target.getY()) {
                    bonus += 2.0f;
                }
                spots.add(new Spot(pos, sc + bonus, netDealt, netSelf, existing));
            }
        }
        if (spots.isEmpty()) {
            return null;
        }
        spots.sort(Comparator.comparingDouble((Spot s) -> s.score()).reversed());
        int sloppiness = skill.trained(Technique.PERFECT_CRYSTAL) ? 1
            : skill.knows(Technique.COUNTER_CRYSTAL) ? Math.min(2, spots.size())
            : Math.min(1 + Math.round(skill.aimError * 3.5f), spots.size());
        return spots.get(brain.random.nextInt(Math.max(1, sloppiness)));
    }

    /**
     * Finds a clickable face point on a solid neighbor block bordering {@code emptyPos} so {@link BotHands#placeAt}
     * places a block cleanly into {@code emptyPos}, even in craters and uneven terrain.
     */
    private @Nullable Vec3 placementAim(BlockPos emptyPos) {
        Level level = bot.level();
        Vec3 eye = bot.getEyePosition();
        double maxReachSq = (BotHands.BLOCK_REACH - 0.12) * (BotHands.BLOCK_REACH - 0.12);
        for (Direction dir : PLACE_ORDER) {
            BlockPos support = emptyPos.relative(dir);
            BlockState supportState = level.getBlockState(support);
            if (supportState.isAir() || supportState.getCollisionShape(level, support).isEmpty()) {
                continue;
            }
            Direction face = dir.getOpposite();
            Vec3 aim = Vec3.atCenterOf(support).add(face.getStepX() * 0.49, face.getStepY() * 0.49, face.getStepZ() * 0.49);
            if (eye.distanceToSqr(aim) > maxReachSq) {
                continue;
            }
            BlockHitResult hit = level.clip(new ClipContext(eye, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, bot));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(support) && hit.getDirection() == face) {
                return aim;
            }
        }
        return null;
    }

    /**
     * Finds any visible, reachable face on {@code blockPos} (top face first, then side faces facing the bot), so
     * crystals and anchors work even when the bot stands lower in a crater.
     */
    private @Nullable Vec3 blockFaceAim(BlockPos blockPos) {
        Level level = bot.level();
        Vec3 eye = bot.getEyePosition();
        double maxReachSq = (BotHands.BLOCK_REACH - 0.12) * (BotHands.BLOCK_REACH - 0.12);
        Vec3 center = Vec3.atCenterOf(blockPos);
        Direction[] order = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN};
        for (Direction face : order) {
            Vec3 aim = center.add(face.getStepX() * 0.48, face.getStepY() * 0.48, face.getStepZ() * 0.48);
            if (eye.distanceToSqr(aim) > maxReachSq) {
                continue;
            }
            BlockHitResult hit = level.clip(new ClipContext(eye, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, bot));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(blockPos)) {
                return aim;
            }
        }
        return null;
    }

    /** Positive if setting off a blast at {@code centre} is a winning trade for this tier. */
    private float score(Vec3 centre, float power, ServerPlayer target, Skill skill, boolean newObsidian, @Nullable BlockPos obbyPos) {
        float netDealt = netDamage(centre, power, target, false, null);
        float netSelf = netDamage(centre, power, bot, newObsidian, obbyPos);
        return scoreValues(netDealt, netSelf, target, skill);
    }

    private float scoreValues(float netDealt, float netSelf, ServerPlayer target, Skill skill) {
        boolean urgentKill = brain.targetJustPopped() || brain.targetUnhanded();
        float minDealt = urgentKill ? POP_MIN_NET_DAMAGE : MIN_NET_DAMAGE;
        if (netDealt < minDealt) {
            return 0f;
        }
        float health = bot.getHealth() + bot.getAbsorptionAmount();
        boolean offTotem = TOTEM.test(bot.getOffhandItem());
        boolean hotbarTotem = hands.onHotbar(TOTEM);
        boolean anyTotem = offTotem || TOTEM.test(bot.getMainHandItem());

        // Never kill ourselves without a totem.
        if (!anyTotem && netSelf >= health - (skill.level >= 2 ? 3.5f : 1.0f)) {
            return 0f;
        }
        // Avoid popping our own totem unless it kills/double-pops an exposed opponent or we can safely double-hand.
        boolean wouldPopSelf = netSelf >= health - 1.5f;
        if (wouldPopSelf) {
            boolean doubleHandSafe = offTotem && hotbarTotem && skill.knows(Technique.CHAIN_CRYSTAL);
            if (!(urgentKill && (doubleHandSafe || netDealt >= 7.5f))) {
                return 0f;
            }
        }

        // Trade evaluation: better tiers strongly prefer clean low-self-damage trades (feet cover, craters, air crystals),
        // without passing up lethal pressure!
        float selfWeight = skill.trained(Technique.PERFECT_CRYSTAL) ? 1.35f
            : skill.knows(Technique.COUNTER_CRYSTAL) ? 1.30f
            : skill.knows(Technique.CHAIN_CRYSTAL) ? 1.25f
            : skill.knows(Technique.HIT_CRYSTAL) ? 1.15f
            : skill.knows(Technique.ANCHOR) ? 1.0f : 0.7f;
        if (urgentKill) {
            selfWeight *= 0.55f;
        }
        float trade = netDealt - netSelf * selfWeight;
        if (trade <= 0.6f && !urgentKill) {
            return 0f;
        }
        // Huge bonus for safe feet-covered / crater / airborne bursts (minimal self-damage, massive target damage).
        if (netSelf <= 3.0f && netDealt >= 7.5f) {
            trade += 4.0f;
        }
        if (urgentKill) {
            trade += 8.0f;
        }
        if (netDealt >= 10.0f) {
            trade += 3.5f;
        }
        if (!target.onGround()) {
            trade += target.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING) ? 4.5f : 2.5f;
        }
        return Math.max(0.1f, trade);
    }

    /**
     * Realistic post-armor + post-enchantment blast damage (in HP) matching vanilla Minecraft's
     * {@code CombatRules} formulas. Accounts for newly placed obsidian shielding the bot's own feet.
     */
    private float netDamage(Vec3 centre, float power, ServerPlayer player, boolean newObsidianCover, @Nullable BlockPos obbyPos) {
        float raw = rawDamage(centre, power, player);
        if (raw <= 0f) {
            return 0f;
        }
        // When evaluating a NEW obsidian block at or above our feet, that obsidian will physically occlude the blast
        // ray to our legs once placed (rawDamage currently raycasts through air).
        if (newObsidianCover && obbyPos != null && player == bot && obbyPos.getY() >= bot.blockPosition().getY()
            && bot.getY() <= obbyPos.getY() + 0.2) {
            raw *= 0.56f;
        }
        float armor = player.getArmorValue();
        float toughness = (float) player.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        float epf = blastEpf(player);
        return applyArmorAndEpf(raw, armor, toughness, epf);
    }

    /** Exact vanilla CombatRules absorption formula for explosions. Package-private for unit tests. */
    static float applyArmorAndEpf(float raw, float armor, float toughness, float epf) {
        if (raw <= 0f) return 0f;
        float f = 2.0f + toughness / 4.0f;
        float g = Mth.clamp(armor - raw / f, armor * 0.2f, 20.0f);
        float afterArmor = raw * (1.0f - g / 25.0f);
        float clampedEpf = Mth.clamp(epf, 0f, 20.0f);
        return afterArmor * (1.0f - clampedEpf / 25.0f);
    }

    /** Exact blast EPF on self (known), or visibly-estimated EPF from armor glint on opponent (fair). */
    private float blastEpf(ServerPlayer player) {
        if (player == bot) {
            int epf = 0;
            for (EquipmentSlot slot : ARMOR_SLOTS) {
                ItemStack piece = player.getItemBySlot(slot);
                if (piece.isEmpty()) continue;
                epf += ItemKinds.enchantLevel(bot.level(), piece, Enchantments.PROTECTION);
                epf += 2 * ItemKinds.enchantLevel(bot.level(), piece, Enchantments.BLAST_PROTECTION);
            }
            return Math.min(20, epf);
        }
        // For opponents, only inspect visible enchantment glint on worn armor pieces (standard ~18 EPF if enchanted).
        int enchantedPieces = 0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            if (player.getItemBySlot(slot).hasFoil()) {
                enchantedPieces++;
            }
        }
        return enchantedPieces == 0 ? 0f : Math.min(20f, enchantedPieces * 4.5f);
    }

    /** Vanilla explosion damage before armor, from distance and cover. */
    private static float rawDamage(Vec3 centre, float power, ServerPlayer player) {
        double reach = power * 2;
        double dist = Math.sqrt(player.distanceToSqr(centre)) / reach;
        if (dist > 1) {
            return 0;
        }
        double impact = (1 - dist) * ServerExplosion.getSeenPercent(centre, player);
        return impact <= 0 ? 0 : (float) ((impact * impact + impact) / 2 * 7 * reach + 1);
    }

    /** Check again just before placement. A player can step over the base during the hotbar switch. */
    static boolean crystalSpace(Level level, BlockPos above) {
        return level.isEmptyBlock(above)
            && level.getEntities((Entity) null, new AABB(above).expandTowards(0, 1, 0)).isEmpty();
    }

    /** Active spacing + strafing during crystal/anchor sequences while staying cleanly inside punch reach. */
    private void crystalMove(ServerPlayer target, BlockPos base, Skill skill, @Nullable EndCrystal activeCrystal) {
        if (activeCrystal != null && !inReach(activeCrystal.getBoundingBox())) {
            // Step toward our placed crystal so we never abandon it just outside 3.0-block punch reach.
            bot.zza = 1f;
            bot.setSprinting(false);
            return;
        }
        Vec3 centre = Vec3.atBottomCenterOf(base).add(0, 1, 0);
        double distBase = bot.position().distanceTo(centre);
        boolean shieldedByHeight = bot.getY() <= base.getY() + 0.1;
        double minSafe = shieldedByHeight ? 2.45 : (skill.knows(Technique.CHAIN_CRYSTAL) ? 2.95 : 2.75);
        // Ideal crystal spacing: 2.95-3.55 blocks from blast center (inside 3.0-block reach to 2x2x2 hitbox edge!).
        if (distBase < minSafe) {
            bot.zza = -0.85f;
        } else if (distBase > 3.55) {
            bot.zza = 0.85f;
        } else {
            bot.zza = 0f;
        }
        bot.setSprinting(false);
        if (skill.strafeSkill > 0.5f) {
            brain.strafe(skill, bot.distanceTo(target));
        }
    }

    /** True when the target is still inside explosion i-frames from our own recent blast. */
    private boolean inOwnBlastIframes(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.CHAIN_CRYSTAL)) {
            return false;
        }
        if (bot.tickCount - lastBlastAt >= 10) {
            return false;
        }
        // Boss & T0/T1 wait for exact hurtTime == 0; T2 may click 1 tick early.
        int allow = skill.knows(Technique.COUNTER_CRYSTAL) ? 0 : 1;
        return target.hurtTime > allow;
    }

    /**
     * Wait until 1-2 ticks before our own blast i-frames end BEFORE placing the crystal, so we never leave a live
     * crystal sitting in front of the opponent for 8 ticks where they can hijack it!
     */
    private boolean waitBeforePlacingCrystal(ServerPlayer target, Skill skill) {
        if (!skill.knows(Technique.CHAIN_CRYSTAL) || bot.tickCount - lastBlastAt >= 10) {
            return false;
        }
        int lead = skill.trained(Technique.PERFECT_CRYSTAL) ? 1 : 2;
        return target.hurtTime > lead;
    }

    /**
     * Obsidian if needed, crystal on it, timed punch (with double-hand safety if risky), then seamlessly chains up to
     * {@code chainsLeft} crystals while the target stays exposed.
     */
    private final class Crystal implements BotAction {
        private static final int MAX_TICKS = 65;
        private final ServerPlayer target;
        private BlockPos base;
        private int chainsLeft;
        private int ticks;
        private int nextClick;
        private int stepTicks;

        Crystal(ServerPlayer target, BlockPos base, int maxChains) {
            this.target = target;
            this.base = base.immutable();
            this.chainsLeft = Math.max(1, maxChains);
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            Level level = bot.level();
            if (++ticks > MAX_TICKS || ++stepTicks > 24 || !target.isAlive() || chainsLeft <= 0) {
                return false;
            }
            if (bot.distanceTo(target) > MAX_TARGET_DIST + 1.0) {
                return false;
            }
            BlockPos above = base.above();
            EndCrystal crystal = level.getEntitiesOfClass(EndCrystal.class, new AABB(above).inflate(0.2),
                c -> c.blockPosition().equals(above)).stream().findFirst().orElse(null);
            crystalMove(target, base, skill, crystal);
            if (crystal != null) {
                return hit(crystal, skill);
            }

            BlockState state = level.getBlockState(base);
            boolean isObby = state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
            if (!isObby) {
                if (!hands.onHotbar(OBSIDIAN) || !BotWorld.isFree(level, base)) {
                    return retarget(skill);
                }
                Vec3 placePt = placementAim(base);
                if (placePt == null) {
                    return retarget(skill);
                }
                boolean ready = fastHold(OBSIDIAN, skill, true);
                boolean aimed = brain.aim.lookAt(placePt, skill);
                if (ready && aimed && ticks >= nextClick && hands.placeAt(base)) {
                    nextClick = ticks + clickPause(skill, true);
                    stepTicks = 0;
                    // Top tiers pre-select crystal immediately for the next tick.
                    if (skill.trained(Technique.PERFECT_CRYSTAL)) {
                        hands.holdNow(END_CRYSTAL);
                    }
                }
                return true;
            }

            if (!hands.onHotbar(END_CRYSTAL)) {
                return false;
            }
            if (!crystalSpace(level, above)) {
                return retarget(skill);
            }
            Vec3 clickPt = blockFaceAim(base);
            if (clickPt == null) {
                return retarget(skill);
            }
            boolean ready = fastHold(END_CRYSTAL, skill, false);
            boolean aimed = brain.aim.lookAt(clickPt, skill);
            // Hold off placing the crystal until 1-2 ticks before crystal i-frames end so the opponent can't steal it!
            if (waitBeforePlacingCrystal(target, skill)) {
                return true;
            }
            if (ready && aimed && ticks >= nextClick && hands.useOnBlock(base)) {
                nextClick = ticks + clickPause(skill, false);
                stepTicks = 0;
                Experiments.count(bot, "crystal placed");
            }
            return true;
        }

        private boolean hit(EndCrystal crystal, Skill skill) {
            Vec3 aimPt = crystalAimPoint(crystal);
            brain.aim.lookAt(aimPt, skill);
            if (!inReach(crystal.getBoundingBox())) {
                // crystalMove() is stepping forward into reach; only abandon if it's way out of reach.
                return crystal.getBoundingBox().distanceToSqr(bot.getEyePosition()) <= 4.5 * 4.5 || retarget(skill);
            }

            // Double-hand hotbar totem right before popping if self-damage could threaten us.
            float selfDmg = netDamage(crystal.position(), CRYSTAL_POWER, bot, false, base);
            float dealtDmg = netDamage(crystal.position(), CRYSTAL_POWER, target, false, null);
            float hp = bot.getHealth() + bot.getAbsorptionAmount();
            boolean anyTotem = TOTEM.test(bot.getOffhandItem()) || TOTEM.test(bot.getMainHandItem());
            if (skill.knows(Technique.CHAIN_CRYSTAL) && hands.onHotbar(TOTEM)
                && (selfDmg >= hp - 6.0f || hp <= 11.0f || !TOTEM.test(bot.getOffhandItem()))) {
                hands.holdNow(TOTEM);
                anyTotem = true;
            }

            // A new block between us and the crystal stops the click, just like a melee swing.
            if (ticks < nextClick || !brain.aim.onTarget(crystal, bot.entityInteractionRange())) {
                return true;
            }
            // Wait for our own previous crystal's 10-tick i-frames to expire so the pop deals 100% full damage.
            if (inOwnBlastIframes(target, skill)) {
                return true;
            }
            // Only abort popping a crystal we already placed if it would kill us without a totem or target ran far out of blast.
            if (dealtDmg < 1.8f || (!anyTotem && selfDmg >= hp - 2.0f)) {
                return retarget(skill);
            }
            bot.attack(crystal);
            hands.swing();
            bot.resetAttackStrengthTicker();
            lastBlastAt = bot.tickCount;
            chainsLeft--;
            stepTicks = 0;
            Experiments.count(bot, "crystal hit");

            if (chainsLeft <= 0 || !target.isAlive() || !hands.onHotbar(END_CRYSTAL)) {
                return false;
            }
            // Immediately check if we can chain another crystal on the same obsidian or a better nearby spot!
            return continueChain(skill);
        }

        private boolean continueChain(Skill skill) {
            // Stop chaining if our offhand popped or health dropped low without a totem.
            if (bot.getOffhandItem().isEmpty() && hands.has(TOTEM)) {
                return false;
            }
            float hp = bot.getHealth() + bot.getAbsorptionAmount();
            if (hp <= skill.healBelow - 2f && !TOTEM.test(bot.getOffhandItem())) {
                return false;
            }
            // Keep chaining on the same obsidian if it's still a strong spot!
            Level level = bot.level();
            BlockPos above = base.above();
            if (level.getBlockState(base).is(Blocks.OBSIDIAN) || level.getBlockState(base).is(Blocks.BEDROCK)) {
                Vec3 centre = Vec3.atBottomCenterOf(base).add(0, 1, 0);
                if (crystalSpace(level, above) && blockFaceAim(base) != null
                    && score(centre, CRYSTAL_POWER, target, skill, false, base) >= 1.5f) {
                    nextClick = ticks + clickPause(skill, false);
                    if (skill.trained(Technique.PERFECT_CRYSTAL)) {
                        hands.holdNow(END_CRYSTAL);
                    }
                    return true;
                }
            }
            return retarget(skill);
        }

        private boolean retarget(Skill skill) {
            if (chainsLeft <= 0 || ticks > MAX_TICKS - 10) {
                return false;
            }
            Spot next = best(target, skill, true);
            if (next == null) {
                return false;
            }
            base = next.pos();
            stepTicks = 0;
            nextClick = ticks + clickPause(skill, !next.existing());
            return true;
        }
    }

    /**
     * Respawn anchor PvP: place anchor, optionally place feet-cover glowstone at T1+ if exposed, charge with 1
     * glowstone, detonate with hotbar totem (double-handing!), and at T2+ leave blast cooldown open to chain a crystal.
     */
    private final class Anchor implements BotAction {
        private static final int MAX_TICKS = 45;
        private final ServerPlayer target;
        private final BlockPos pos;
        private @Nullable BlockPos coverPos;
        private boolean coverTried;
        private int ticks;
        private int nextClick;

        Anchor(ServerPlayer target, BlockPos pos) {
            this.target = target;
            this.pos = pos.immutable();
        }

        @Override
        public boolean tick() {
            Skill skill = bot.skill();
            var level = bot.level();
            if (++ticks > MAX_TICKS || !target.isAlive() || RespawnAnchorBlock.canSetSpawn(level, pos)) {
                return false;
            }
            crystalMove(target, pos, skill, null);

            BlockState state = level.getBlockState(pos);
            if (!state.is(Blocks.RESPAWN_ANCHOR)) {
                if (!hands.onHotbar(ANCHOR) || !BotWorld.isFree(level, pos)) {
                    return false;
                }
                Vec3 placePt = placementAim(pos);
                if (placePt == null) {
                    return false;
                }
                boolean ready = fastHold(ANCHOR, skill, true);
                boolean aimed = brain.aim.lookAt(placePt, skill);
                if (ready && aimed && ticks >= nextClick && hands.placeAt(pos)) {
                    nextClick = ticks + clickPause(skill, true);
                    if (skill.trained(Technique.PERFECT_CRYSTAL)) {
                        hands.holdNow(GLOWSTONE);
                    }
                }
                return true;
            }

            // T1+ anchor feet-cover: if bot stands exposed on the same Y level, place 1 glowstone between bot's feet and the anchor.
            if (skill.knows(Technique.COUNTER_CRYSTAL) && !coverTried && state.getValue(RespawnAnchorBlock.CHARGE) > 0) {
                coverTried = true;
                float selfDmg = netDamage(Vec3.atCenterOf(pos), ANCHOR_POWER, bot, false, null);
                if (selfDmg > 4.5f && bot.blockPosition().getY() >= pos.getY() && hands.onHotbar(GLOWSTONE)) {
                    BlockPos mid = feetCoverSpot(pos);
                    if (mid != null && placementAim(mid) != null) {
                        coverPos = mid;
                    }
                }
            }
            if (coverPos != null) {
                Vec3 pt = placementAim(coverPos);
                if (pt != null && BotWorld.isFree(level, coverPos) && BotWorld.noEntities(level, coverPos) && hands.onHotbar(GLOWSTONE)) {
                    boolean ready = fastHold(GLOWSTONE, skill, false);
                    boolean aimed = brain.aim.lookAt(pt, skill);
                    if (ready && aimed && ticks >= nextClick && hands.placeAt(coverPos)) {
                        nextClick = ticks + clickPause(skill, false);
                        coverPos = null;
                    }
                    return true;
                }
                coverPos = null;
            }

            Vec3 clickPt = blockFaceAim(pos);
            if (clickPt == null) {
                return false;
            }
            boolean aimed = brain.aim.lookAt(clickPt, skill);
            if (state.getValue(RespawnAnchorBlock.CHARGE) == 0) {
                if (!hands.onHotbar(GLOWSTONE)) {
                    return false;
                }
                if (fastHold(GLOWSTONE, skill, false) && aimed && ticks >= nextClick && hands.useOnBlock(pos)) {
                    nextClick = ticks + clickPause(skill, false);
                }
                return true;
            }
            // Wait for our own blast i-frames to clear so the anchor deals full damage.
            if (inOwnBlastIframes(target, skill)) {
                return true;
            }
            // Click with hotbar totem (double-hand safety), else sword, else any non-glowstone item.
            Predicate<ItemStack> trigger = hands.onHotbar(TOTEM) ? TOTEM
                : hands.onHotbar(ItemKinds::isSword) ? ItemKinds::isSword : s -> !GLOWSTONE.test(s);
            if (fastHold(trigger, skill, false) && aimed && ticks >= nextClick && hands.useOnBlock(pos)) {
                lastBlastAt = bot.tickCount;
                Experiments.count(bot, "anchor blast");
                // T2+ chains directly from an anchor blast into an immediate crystal!
                if (skill.knows(Technique.CHAIN_CRYSTAL)) {
                    brain.cooldown("blast", 1);
                }
                return false;
            }
            return true;
        }

        private @Nullable BlockPos feetCoverSpot(BlockPos anchorPos) {
            Vec3 fromBot = Vec3.atCenterOf(anchorPos).subtract(bot.position()).multiply(1, 0, 1);
            if (fromBot.lengthSqr() < 1.5 * 1.5) return null;
            Vec3 step = fromBot.normalize();
            BlockPos candidate = BlockPos.containing(bot.getX() + step.x, bot.getY(), bot.getZ() + step.z);
            if (candidate.equals(anchorPos) || candidate.equals(bot.blockPosition())) return null;
            return BotWorld.isFree(bot.level(), candidate) && BotWorld.noEntities(bot.level(), candidate) ? candidate : null;
        }
    }

    /** Practiced hotbar flick for top tiers (T1+ on crystals, T0/Boss everywhere), normal switch wait below. */
    private boolean fastHold(Predicate<ItemStack> item, Skill skill, boolean placement) {
        if (skill.trained(Technique.PERFECT_CRYSTAL) || (!placement && skill.knows(Technique.COUNTER_CRYSTAL))) {
            return hands.holdNow(item);
        }
        return hands.hold(item);
    }

    /** Click cadence between crystal/anchor steps, scaled sharply across T5..Boss. */
    static int clickPause(Skill skill, boolean afterBlockPlace) {
        if (skill.trained(Technique.COUNTER_ENTRY)) return 0; // Final Boss: frame-perfect
        if (skill.trained(Technique.PERFECT_CRYSTAL)) return afterBlockPlace ? 1 : 0; // T0
        if (skill.knows(Technique.COUNTER_CRYSTAL)) return 1; // T1
        if (skill.knows(Technique.CHAIN_CRYSTAL)) return 1; // T2
        if (skill.knows(Technique.HIT_CRYSTAL)) return 2; // T3
        if (skill.knows(Technique.ANCHOR)) return 4; // T4
        return 6; // T5
    }

    static int maxChains(Skill skill) {
        if (skill.trained(Technique.COUNTER_ENTRY)) return 6; // Boss
        if (skill.trained(Technique.PERFECT_CRYSTAL)) return 5; // T0
        if (skill.knows(Technique.COUNTER_CRYSTAL)) return 4; // T1
        if (skill.knows(Technique.CHAIN_CRYSTAL)) return 3; // T2
        if (skill.knows(Technique.HIT_CRYSTAL)) return 2; // T3
        return 1; // T4, T5
    }

    static int blastCooldown(Skill skill) {
        if (skill.trained(Technique.PERFECT_CRYSTAL)) return 1; // T0, Boss
        if (skill.knows(Technique.COUNTER_CRYSTAL)) return 2; // T1
        if (skill.knows(Technique.CHAIN_CRYSTAL)) return 3; // T2
        if (skill.knows(Technique.HIT_CRYSTAL)) return 6; // T3
        if (skill.knows(Technique.ANCHOR)) return 11; // T4
        return 18; // T5
    }

    static int anchorCooldown(Skill skill) {
        if (skill.trained(Technique.COUNTER_ENTRY)) return 10; // Boss
        if (skill.trained(Technique.PERFECT_CRYSTAL)) return 14; // T0
        if (skill.knows(Technique.COUNTER_CRYSTAL)) return 18; // T1
        if (skill.knows(Technique.CHAIN_CRYSTAL)) return 26; // T2
        if (skill.knows(Technique.HIT_CRYSTAL)) return 40; // T3
        return 60; // T4
    }
}
