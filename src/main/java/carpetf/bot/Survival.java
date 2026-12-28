package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

import static carpetf.bot.ItemKinds.TOTEM;
import static carpetf.bot.ItemKinds.WATER_BUCKET;
import static carpetf.bot.ItemKinds.WIND_CHARGE;
import static carpetf.bot.ItemKinds.XP_BOTTLE;

/**
 * Staying alive: golden apples, potions, totems and shields, and water for webs, fire and falls. Everything here
 * works from what a player could see or know: its own health and items, and what the opponent visibly does.
 */
final class Survival {
    /** At or below this, it heals even mid-combo. */
    private static final float CRITICAL_HEALTH = 6f;
    private static final float WIND_ESCAPE_HEALTH = 8f;
    private static final float TURTLE_HEALTH = 10f;
    /** Re-throw a buff potion when less than this many ticks of the effect are left. */
    private static final int REFRESH_TICKS = 100;
    /** Damaged share of a mending item at which it throws XP bottles. */
    private static final float REPAIR_AT = 0.25f;
    private static final float TOTEM_HYSTERESIS = 4f;
    /** A raised shield takes this long before it blocks anything. */
    private static final int SHIELD_WARMUP = 5;
    /** An opponent closer than this could hit next tick: their reach plus a step. */
    private static final double THREAT_RANGE = 3.6;
    /** Without good timing, it keeps the shield up this long after getting hit. */
    private static final int SHIELD_AFTER_HIT = 14;
    /** At 3 hunger bars or less a player can't sprint. */
    private static final int HUNGRY = 6;
    private static final List<EquipmentSlot> REPAIRED = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST,
        EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND);

    private final BotBrain brain;
    private final FakePlayer bot;
    private final BotHands hands;
    /** The current target set it on fire, so it keeps fire resistance up for this fight. */
    private boolean burned;
    private int lastSinceSwing;
    /** How far off its guess of the opponent's swing rhythm is, rolled per swing it sees. */
    private int rhythmError;

    Survival(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
        this.hands = brain.hands;
    }

    void onNewTarget() {
        burned = false;
    }

    // --- offhand ---

    /** A totem when low or without a usable shield, the shield otherwise. */
    private @Nullable Predicate<ItemStack> wantedOffhand(Skill skill) {
        ItemStack offhand = bot.getOffhandItem();
        boolean offTotem = !offhand.isEmpty() && offhand.getItem() == Items.TOTEM_OF_UNDYING;
        boolean hasTotem = offTotem;
        boolean hasShield = !offhand.isEmpty() && offhand.getItem() == Items.SHIELD
            && !bot.getCooldowns().isOnCooldown(offhand);
        boolean checkMace = skill.knows(Technique.MACE_DEFENSE);
        ServerPlayer target = brain.target();
        Item targetMain = target != null && !target.getMainHandItem().isEmpty() ? target.getMainHandItem().getItem() : null;
        boolean maces = checkMace && targetMain == Items.MACE;
        boolean blasts = targetMain == Items.END_CRYSTAL || targetMain == Items.RESPAWN_ANCHOR;

        Inventory inv = bot.getInventory();
        int n = inv.getNonEquipmentItems().size();
        for (int i = 0; i < n; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            Item item = s.getItem();
            if (!hasTotem && item == Items.TOTEM_OF_UNDYING) {
                hasTotem = true;
            } else if (!hasShield && item == Items.SHIELD && !bot.getCooldowns().isOnCooldown(s)) {
                hasShield = true;
            } else if (checkMace && !maces && item == Items.MACE) {
                maces = true;
            } else if (!blasts && (item == Items.END_CRYSTAL || item == Items.RESPAWN_ANCHOR)) {
                blasts = true;
            }
            if (hasTotem && hasShield && (!checkMace || maces) && blasts) {
                break;
            }
        }
        // Once holding a totem, keep it until health is clearly back up, so it doesn't swap back and forth.
        float totemHealth = skill.totemHealth + (offTotem ? TOTEM_HYSTERESIS : 0);
        if (hasTotem && (!hasShield || maces || blasts || bot.getHealth() <= totemHealth)) {
            return TOTEM;
        }
        return hasShield ? ItemKinds::isShield : null;
    }

    /** The offhand item it wants, if that's only in the inventory, so it has to be put there with it open. */
    @Nullable Predicate<ItemStack> offhandFromInventory(Skill skill) {
        Predicate<ItemStack> wanted = wantedOffhand(skill);
        if (wanted == null || wanted.test(bot.getOffhandItem()) || hands.onHotbar(wanted) || !hands.has(wanted)) {
            return null;
        }
        return wanted;
    }

    /** Right after a totem pops the offhand is empty, and filling it beats anything else. @return true if started */
    boolean offhandEmergency(Skill skill) {
        boolean empty = bot.getOffhandItem().isEmpty() && wantedOffhand(skill) != null;
        return brain.noticed("empty offhand", empty, skill) && swapOffhand(skill, true);
    }

    /** Swaps shield and totem as its health changes. @return true if it started a swap */
    boolean manageOffhand(Skill skill) {
        Predicate<ItemStack> wanted = wantedOffhand(skill);
        boolean change = wanted != null && !wanted.test(bot.getOffhandItem()) && !usingOffhand();
        return brain.noticed("offhand", change, skill) && swapOffhand(skill, false);
    }

    /** From the hotbar: select it and press F. From the inventory: only when urgent, else at the next refill. */
    private boolean swapOffhand(Skill skill, boolean urgent) {
        Predicate<ItemStack> wanted = wantedOffhand(skill);
        if (wanted == null) {
            return false;
        }
        if (hands.onHotbar(wanted)) {
            brain.start(new OffhandSwap(brain, wanted));
            return true;
        }
        if (urgent && hands.has(wanted)) {
            brain.start(new Refill(brain));
            return true;
        }
        return false;
    }

    private boolean usingOffhand() {
        return bot.isUsingItem() && bot.getUsedItemHand() == InteractionHand.OFF_HAND;
    }

    /** Selects the item on the hotbar, then presses F once the switch is done. */
    private static final class OffhandSwap implements BotAction {
        private final BotBrain brain;
        private final Predicate<ItemStack> wanted;
        private int ticks;

        OffhandSwap(BotBrain brain, Predicate<ItemStack> wanted) {
            this.brain = brain;
            this.wanted = wanted;
        }

        @Override
        public boolean tick() {
            FakePlayer bot = brain.bot;
            if (++ticks > 20 || wanted.test(bot.getOffhandItem())) {
                return false;
            }
            if (!brain.hands.hold(wanted)) {
                return brain.hands.onHotbar(wanted);
            }
            if (bot.isUsingItem()) {
                bot.stopUsingItem();
            }
            brain.hands.swapWithOffhand(bot.getInventory().getSelectedSlot());
            return false;
        }
    }

    // --- shield ---

    /**
     * Raises the shield while a hit is coming and the bot can't swing yet. Average players put it up after getting
     * hit; good players read the opponent's swing rhythm and raise it just before the next charged hit (a shield
     * needs a quarter second before it blocks), and never against an axe.
     *
     * @param attackReady the bot could hit right now, so the shield comes down instead
     * @return true while blocking
     */
    boolean shieldBlock(ServerPlayer target, Skill skill, boolean attackReady) {
        ItemStack offhand = bot.getOffhandItem();
        boolean raised = usingOffhand();
        boolean want = skill.knows(Technique.SHIELD) && ItemKinds.isShield(offhand)
            && !bot.getCooldowns().isOnCooldown(offhand) && !attackReady && threatened(target, skill);
        if (want && !raised) {
            if (bot.isUsingItem()) {
                bot.stopUsingItem();
            }
            hands.use(InteractionHand.OFF_HAND);
        } else if (!want && raised) {
            bot.stopUsingItem();
        }
        return want;
    }

    private boolean threatened(ServerPlayer target, Skill skill) {
        // Someone blocking, eating or drinking can't hit; out of their reach they can't either.
        if (target.isUsingItem() || bot.distanceTo(target) > THREAT_RANGE || !isFacingBot(target)) {
            return false;
        }
        if (!skill.knows(Technique.SHIELD_TIMING)) {
            int sinceHit = bot.tickCount - bot.getLastHurtByMobTimestamp();
            return bot.getLastHurtByMob() == target && sinceHit >= skill.reactionTicks && sinceHit < SHIELD_AFTER_HIT;
        }
        if (ItemKinds.isAxe(target.getMainHandItem())) {
            return false;
        }
        // A player sees the swing, knows the weapon, and counts: that's the whole read.
        int sinceSwing = ((SwingTracker) target).carpetf$ticksSinceSwing();
        if (sinceSwing < lastSinceSwing) {
            rhythmError = Math.round((float) brain.random.nextGaussian() * skill.timingError);
        }
        lastSinceSwing = sinceSwing;
        float untilCharged = target.getCurrentItemAttackStrengthDelay() - sinceSwing + rhythmError;
        return untilCharged <= SHIELD_WARMUP + 1;
    }

    private boolean isFacingBot(ServerPlayer target) {
        Vec3 toBot = bot.getEyePosition().subtract(target.getEyePosition()).normalize();
        return target.getLookAngle().dot(toBot) > 0.8;
    }

    // --- emergencies ---

    /** Big fall: looks down and places water just before landing (T2+), then picks it back up. */
    boolean clutch(Skill skill) {
        if (!skill.knows(Technique.WATER_CLUTCH) || bot.onGround() || bot.isInWater() || bot.getDeltaMovement().y > -0.5
            || !brain.ready("water") || !hands.onHotbar(WATER_BUCKET)) {
            return false;
        }
        Vec3 feet = bot.position();
        BlockHitResult ground = bot.level().clip(new ClipContext(feet, feet.add(0, -24, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, bot));
        if (ground.getType() != HitResult.Type.BLOCK || !bot.level().getFluidState(ground.getBlockPos()).isEmpty()) {
            return false;
        }
        double height = feet.y - ground.getLocation().y;
        int featherFalling = ItemKinds.enchantLevel(bot.level(), bot.getItemBySlot(EquipmentSlot.FEET), Enchantments.FEATHER_FALLING);
        if ((bot.fallDistance + height - 3) * (1 - 0.12 * featherFalling) < 4) {
            return false;
        }
        brain.cooldown("water", 60);
        brain.start(UseItem.pourWater(brain, 60, 3, () -> true));
        return true;
    }

    /** @return true if the bot started getting out of a block or a web, or putting out a fire */
    boolean emergency(Skill skill) {
        return escapeBlock() || escapeWeb(skill) || extinguish(skill);
    }

    /** Inside a block (pushed into a wall, landed a pearl in one): digs out, head first. */
    private boolean escapeBlock() {
        Level level = bot.level();
        AABB box = bot.getBoundingBox().deflate(1.0E-3);
        if (level.noBlockCollision(bot, box)) {
            return false;
        }
        BlockPos best = null;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
            BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState state = level.getBlockState(pos);
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (shape.isEmpty() || state.getDestroyProgress(bot, level, pos) <= 0
                || !shape.move(pos.getX(), pos.getY(), pos.getZ()).bounds().intersects(box)) {
                continue;
            }
            if (best == null || pos.getY() > best.getY()) {
                best = pos.immutable();
            }
        }
        if (best == null) {
            return false;
        }
        brain.start(new MineBlock(brain, best));
        return true;
    }

    /** Stuck in a cobweb: water washes it away (T4+), otherwise it's cut out, fastest with a sword. */
    private boolean escapeWeb(Skill skill) {
        BlockPos web = BotWorld.touchingWeb(bot);
        if (web == null) {
            return false;
        }
        ServerPlayer target = brain.target();
        boolean low = target != null && bot.getHealth() <= skill.healBelow;
        // Low and stuck with them close: pearl out (T4+), or web its own head so nothing gets through and heal in
        // there (T3+), or splash a heal before washing out. Worse players just wash or cut their way out.
        if (low && brain.webPlay.pearlOut(target, skill)) {
            return true;
        }
        if (low && skill.knows(Technique.WEB_BUBBLE) && !Experiments.on(bot, "nowebbubble") && bot.distanceTo(target) < 5
            && bubbleHeal(target, skill, true)) {
            return true;
        }
        if (low && skill.knows(Technique.SAFE_HEAL) && brain.ready("potion")
            && throwPotion(MobEffects.INSTANT_HEALTH, skill, true)) {
            return true;
        }
        if (brain.ready("water") && hands.onHotbar(WATER_BUCKET)) {
            brain.cooldown("water", 45);
            brain.start(UseItem.washWeb(brain, web));
            return true;
        }
        // A source placed on top needs a fluid tick before it clears the web.
        if (bot.level().getFluidState(web.above()).is(net.minecraft.tags.FluidTags.WATER)
            && !brain.ready("water")) return true;
        brain.start(new MineBlock(brain, web));
        return true;
    }

    /** The kit has healing it can use: golden apples or healing potions on the hotbar or in the inventory. */
    boolean canHeal() {
        return hands.has(ItemKinds::isGoldenApple) || hands.has(ItemKinds.splashWith(MobEffects.INSTANT_HEALTH));
    }

    boolean hasShield() {
        return ItemKinds.isShield(bot.getOffhandItem()) && !bot.getCooldowns().isOnCooldown(bot.getOffhandItem());
    }

    /** Heals now, whatever the health threshold says (the tactical layer decided there is room). */
    boolean healNow(Skill skill, boolean appleOk) {
        if (bot.isUsingItem()) return false;
        if (brain.ready("potion") && bot.getHealth() <= bot.getMaxHealth() - 6 && throwPotion(MobEffects.INSTANT_HEALTH, skill, true)) {
            return true;
        }
        return appleOk && !bot.hasEffect(MobEffects.REGENERATION) && startEating(skill);
    }

    /** On fire without fire resistance: water at its feet (T4+), picked back up a moment later. */
    private boolean extinguish(Skill skill) {
        if (!skill.knows(Technique.WATER) || !bot.isOnFire() || bot.hasEffect(MobEffects.FIRE_RESISTANCE)
            || bot.isInWaterOrRain() || bot.isInLava() || !bot.onGround() || !brain.ready("water")
            || !hands.onHotbar(WATER_BUCKET)) {
            return false;
        }
        brain.cooldown("water", 20);
        brain.start(UseItem.pourWater(brain, 20, 3, () -> true));
        return true;
    }

    // --- fighting ---

    /** Healing potions, turtle master, escapes, golden apples and hunger. @return true if it started something */
    boolean recover(ServerPlayer target, Skill skill) {
        float health = bot.getHealth();
        // Not just its target: in a 2v1 the other one standing next to it makes healing just as unsafe.
        double dist = brain.closestThreat(target);
        boolean low = brain.noticed("low health", health <= skill.healBelow, skill);
        // HEAL_TIMING (T2+): a little above its threshold it still heals when it can see nothing is coming: their swing
        // was just spent and they're out of reach, or they're eating or stuck in a web themselves.
        if (!low && skill.knows(Technique.HEAL_TIMING) && !Experiments.on(bot, "nohealtiming") && health <= skill.healBelow + 4
            && !bot.hasEffect(MobEffects.REGENERATION)) {
            // 1.1.6: a spent swing is an opening for an instant potion, not for a 1.6 s apple (they recharge in 0.6 s
            // and close in long before it's eaten). T2 died eating in 22 of 31 dia-v2 deaths with the old rule. An apple
            // needs a real window: they're eating, webbed, or far away.
            // Measured: the apple-only rule lost 3-13 (T2) and 2-14 (T1) against the old rule: early apples in short gaps
            // pay off (absorption), and waiting forces worse eats later. Kept only as the "appleonly" test flag.
            boolean opening = Experiments.on(bot, "appleonly") ? brain.appleOpening(target) : brain.healOpening(target);
            if (opening) {
                low = true;
                Experiments.count(bot, "heal opening");
                DebugLog.note(bot, "heal opening: they can't punish an apple now");
            } else if (brain.healOpening(target) && brain.ready("potion") && throwPotion(MobEffects.INSTANT_HEALTH, skill, true)) {
                Experiments.count(bot, "heal opening potion");
                DebugLog.note(bot, "heal opening: potion while their swing is spent");
                return true;
            }
        }
        // Good players heal once knocked away rather than mid-combo, unless it's now or never.
        boolean safe = !skill.knows(Technique.SAFE_HEAL) || dist > 4 || health <= CRITICAL_HEALTH || brain.relentlessHealer();
        if (low && safe && brain.ready("potion") && throwPotion(MobEffects.INSTANT_HEALTH, skill, true)) {
            return true;
        }
        if (skill.knows(Technique.TURTLE_MASTER) && health <= TURTLE_HEALTH && dist < 4
            && !bot.hasEffect(MobEffects.RESISTANCE) && brain.ready("potion") && throwPotion(MobEffects.RESISTANCE, skill, true)) {
            return true;
        }
        if (escape(target, skill, health, dist)) {
            return true;
        }
        // Regeneration (a gapple's, or a popped totem's) heals slowly: near death, eat anyway for the absorption.
        boolean regenerating = bot.hasEffect(MobEffects.REGENERATION) && health > CRITICAL_HEALTH;
        if (low && !regenerating && pressed(target, dist) && bubbleHeal(target, skill)) {
            return true;
        }
        if (low && safe && !regenerating && startEating(skill)) {
            return true;
        }
        boolean hungry = bot.getFoodData().getFoodLevel() <= HUNGRY;
        if (hungry && (!skill.knows(Technique.SAFE_HEAL) || dist > 6) && startEating(skill)) {
            return true;
        }
        boolean crystalRepair = brain.explosives().activeKit() && skill.knows(Technique.HIT_CRYSTAL) && dist > 7 && armorCritical();
        return skill.knows(Technique.SAFE_HEAL) && !brain.relentlessHealer() && (dist > 14 || crystalRepair) && repairArmor(skill);
    }

    /** Low on health: wind charge escape (T3+), or pearl out in Crystal PvP when out of hotbar/offhand totems. */
    private boolean escape(ServerPlayer target, Skill skill, float health, double dist) {
        if (brain.explosives().activeKit() && skill.knows(Technique.PEARL_ESCAPE) && skill.knows(Technique.CHAIN_CRYSTAL)
            && !Experiments.on(bot, "nopearl") && brain.ready("pearl") && dist < 6.5
            && !TOTEM.test(bot.getOffhandItem()) && !hands.onHotbar(TOTEM) && hands.has(TOTEM)
            && hands.onHotbar(ItemKinds.PEARL)) {
            brain.cooldown("pearl", skill.cooldown(80));
            brain.start(UseItem.throwToward(brain, ItemKinds.PEARL, 20, () -> {
                if (brain.target() != target || !target.isAlive()) return null;
                Vec3 away = bot.position().subtract(target.position()).multiply(1, 0, 1);
                if (away.lengthSqr() < 1.0E-4) return null;
                Vec3 goal = bot.position().add(away.normalize().scale(14));
                return new float[] {hands.yawTo(goal), -22f};
            }, 6f));
            return true;
        }
        if (!brain.ready("wind")) {
            return false;
        }
        if (skill.knows(Technique.WIND_ESCAPE) && health <= WIND_ESCAPE_HEALTH && dist < 4 && bot.onGround()
            && hands.ready(WIND_CHARGE) && Ranged.windReady(brain)) {
            Ranged.reserveWind(brain, skill);
            brain.start(UseItem.throwToward(brain, WIND_CHARGE, 30, () -> {
                if (brain.target() != target || !target.isAlive() || !bot.onGround()
                    || bot.distanceTo(target) >= 4 || bot.getHealth() > WIND_ESCAPE_HEALTH) return null;
                return new float[] {bot.getYRot(), 90f};
            }, 5f));
            return true;
        }
        return false;
    }

    /** Strength and speed when they run out (T4+), fire resistance when burning or facing fire aspect (T3+). */
    boolean buff(ServerPlayer target, Skill skill) {
        if (bot.isOnFire() && bot.getLastHurtByMob() == target) {
            burned = true;
        }
        if (!skill.knows(Technique.BUFF_POTIONS) || !brain.ready("potion")
            || (skill.knows(Technique.SAFE_HEAL) && bot.distanceTo(target) <= 5)) {
            return false;
        }
        boolean fire = bot.isOnFire() || bot.isInLava() || (skill.knows(Technique.FIRE_RESISTANCE) && burned);
        return (fire && needs(MobEffects.FIRE_RESISTANCE) && throwPotion(MobEffects.FIRE_RESISTANCE, skill, false))
            || (needs(MobEffects.STRENGTH) && throwPotion(MobEffects.STRENGTH, skill, false))
            || (needs(MobEffects.SPEED) && throwPotion(MobEffects.SPEED, skill, false));
    }

    private boolean needs(Holder<MobEffect> effect) {
        MobEffectInstance current = bot.getEffect(effect);
        return current == null || (!current.isInfiniteDuration() && current.getDuration() < REFRESH_TICKS);
    }

    /** Looks down and splashes itself. Good players back away while doing it; worse ones stand still. */
    private boolean throwPotion(Holder<MobEffect> effect, Skill skill, boolean healing) {
        Predicate<ItemStack> potion = ItemKinds.splashWith(effect);
        if (!hands.ready(potion)) {
            return false;
        }
        brain.cooldown("potion", skill.cooldown(15));
        Runnable movement = skill.knows(Technique.SAFE_HEAL) && healing && !brain.relentlessHealer() ? brain::backOff : null;
        brain.start(UseItem.throwDown(brain, potion, movement, () -> { }));
        return true;
    }

    /** Close enough to land hits on an apple, and free to: not webbed down, not busy eating itself. */
    private boolean pressed(ServerPlayer target, double dist) {
        boolean stuck = BotWorld.isWeb(bot.level(), target.blockPosition()) && dist > THREAT_RANGE;
        return dist < 7 && !stuck && !(target.isUsingItem() && !target.isBlocking());
    }

    /** Webs itself in, then eats inside ({@link Technique#BUBBLE_HEAL}). @return true if it started */
    private boolean bubbleHeal(ServerPlayer target, Skill skill) {
        return bubbleHeal(target, skill, false);
    }

    private boolean bubbleHeal(ServerPlayer target, Skill skill, boolean webbed) {
        if (!(webbed || (skill.knows(Technique.BUBBLE_HEAL) && Experiments.on(bot, "bubbleheal"))) || !bot.onGround()
            || !hands.onHotbar(ItemKinds.COBWEB) || !hands.onHotbar(ItemKinds::isGoldenApple) || !brain.ready("bubble heal")
            || !BotWorld.isFree(bot.level(), bot.blockPosition()) && !BotWorld.isWeb(bot.level(), bot.blockPosition())
            || !BotWorld.isFree(bot.level(), bot.blockPosition().above()) && !BotWorld.isWeb(bot.level(), bot.blockPosition().above())) {
            return false;
        }
        brain.cooldown("bubble heal", skill.cooldown(100));
        Experiments.count(bot, "bubble heal");
        brain.start(new BubbleHeal(brain, target));
        return true;
    }

    /**
     * Centres on its block, webs its feet and then its head (looking straight down, the second web goes on top of the
     * first), then eats inside. A crosshair stops at the web's outline, so nobody can hit it until the web is cut.
     */
    private final class BubbleHeal implements BotAction {
        private static final int MAX_TICKS = 40;
        private final BotBrain brain;
        private final ServerPlayer target;
        private final BlockPos feet;
        private int ticks;
        private @Nullable Eat eat;

        BubbleHeal(BotBrain brain, ServerPlayer target) {
            this.brain = brain;
            this.target = target;
            this.feet = bot.blockPosition();
        }

        @Override
        public boolean tick() {
            if (eat != null) {
                // The head web got cut: the feet one now just holds it still for crits. Out, and eat elsewhere.
                if (!BotWorld.isWeb(bot.level(), feet.above()) && Experiments.on(bot, "bubbleleave")) {
                    eat.cancel();
                    return false;
                }
                return eat.tick();
            }
            Skill skill = bot.skill();
            if (++ticks > MAX_TICKS || !target.isAlive() || !hands.onHotbar(ItemKinds.COBWEB)) {
                return false;
            }
            Level level = bot.level();
            boolean feetDone = BotWorld.isWeb(level, feet);
            boolean headDone = BotWorld.isWeb(level, feet.above());
            if (feetDone && headDone) {
                eat = new Eat(brain, false);
                return eat.tick();
            }
            bot.setSprinting(false);
            // A bubble only covers a player standing in the middle of the block.
            Vec3 centre = Vec3.atBottomCenterOf(feet);
            Vec3 off = centre.subtract(bot.position()).multiply(1, 0, 1);
            if (!feetDone && off.length() > 0.15) {
                if (!bot.blockPosition().equals(feet)) return false;
                double yaw = Math.toRadians(bot.getYRot());
                Vec3 dir = off.normalize();
                bot.zza = (float) ((dir.z * Math.cos(yaw) - dir.x * Math.sin(yaw)) * Math.min(1, off.length() * 3));
                bot.xxa = (float) ((dir.x * Math.cos(yaw) + dir.z * Math.sin(yaw)) * Math.min(1, off.length() * 3));
            }
            boolean ready = hands.hold(ItemKinds.COBWEB);
            brain.aim.lookDown(skill);
            if (ready && bot.getXRot() >= 80f && (feetDone || off.length() <= 0.15)) {
                hands.placeAt(feetDone ? feet.above() : feet);
            }
            return true;
        }

        @Override
        public void cancel() {
            if (eat != null) eat.cancel();
        }
    }

    /** Starts eating a golden apple. Good players back away while eating; worse ones just stand there. */
    private boolean startEating(Skill skill) {
        if (!hands.ready(ItemKinds::isGoldenApple)) {
            return false;
        }
        brain.start(new Eat(brain, skill.knows(Technique.SAFE_HEAL) && !brain.relentlessHealer()));
        return true;
    }

    private static final class Eat implements BotAction {
        private static final int MAX_TICKS = 60;
        private final BotBrain brain;
        private final boolean backOff;
        private boolean started;
        private int ticks;
        private int lastHurtTime;

        Eat(BotBrain brain, boolean backOff) {
            this.brain = brain;
            this.backOff = backOff;
        }

        @Override
        public boolean tick() {
            FakePlayer bot = brain.bot;
            if (++ticks > MAX_TICKS) {
                return false;
            }
            ServerPlayer target = brain.target();
            if (target != null) {
                brain.aim.track(target, bot.skill());
                if (backOff) {
                    brain.backOff();
                }
            }
            bot.setSprinting(false);
            if (!started) {
                if (!brain.hands.hold(ItemKinds::isGoldenApple)) {
                    return brain.hands.onHotbar(ItemKinds::isGoldenApple);
                }
                if (bot.isUsingItem()) {
                    bot.stopUsingItem();
                }
                started = brain.hands.use() && bot.isUsingItem();
                if (started) Experiments.count(bot, "eat");
                return started;
            }
            if (bot.hurtTime > lastHurtTime) Experiments.count(bot, "hit while eating");
            lastHurtTime = bot.hurtTime;
            return bot.isUsingItem();
        }

        @Override
        public void cancel() {
            if (started) {
                brain.bot.stopUsingItem();
            }
        }
    }

    // --- no target ---

    /** Between fights: offhand, mending, food, health. */
    void maintain(Skill skill) {
        if (manageOffhand(skill) || repairArmor(skill)) {
            return;
        }
        boolean peckish = bot.getFoodData().getFoodLevel() <= 14;
        boolean hurt = bot.getHealth() < skill.healBelow
            && (!bot.hasEffect(MobEffects.REGENERATION) || bot.getHealth() <= CRITICAL_HEALTH);
        if (peckish || hurt) {
            startEating(skill);
        }
    }

    /** Throws XP bottles at its feet while mending gear is worn (T4+), from the hotbar. */
    private boolean repairArmor(Skill skill) {
        if (!skill.knows(Technique.XP_REPAIR) || !brain.ready("xp") || !needsRepair() || !hands.ready(XP_BOTTLE)) {
            return false;
        }
        brain.cooldown("xp", 40);
        brain.start(new Repair(brain));
        return true;
    }

    private boolean needsRepair() {
        return armorDamaged(REPAIR_AT);
    }

    private boolean armorCritical() {
        return armorDamaged(0.65f);
    }

    private boolean armorDamaged(float threshold) {
        for (EquipmentSlot slot : REPAIRED) {
            ItemStack stack = bot.getItemBySlot(slot);
            if (stack.isDamageableItem() && stack.getDamageValue() >= stack.getMaxDamage() * threshold
                && ItemKinds.enchantLevel(bot.level(), stack, Enchantments.MENDING) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Looks down and throws bottles every few ticks until mended, or until someone comes close. */
    private final class Repair implements BotAction {
        private static final int MAX_TICKS = 200;
        private static final int THROW_EVERY = 3;
        private final BotBrain brain;
        private int ticks;
        private int lastThrow = -THROW_EVERY;

        Repair(BotBrain brain) {
            this.brain = brain;
        }

        @Override
        public boolean tick() {
            ServerPlayer target = brain.target();
            double abortDist = armorCritical() ? 6 : 10;
            if (++ticks > MAX_TICKS || !needsRepair() || !hands.onHotbar(XP_BOTTLE)
                || (target != null && bot.distanceTo(target) < abortDist)) {
                return false;
            }
            Skill skill = bot.skill();
            brain.aim.lookDown(skill);
            if (hands.hold(XP_BOTTLE) && bot.getXRot() >= 75f && ticks - lastThrow >= THROW_EVERY && hands.use()) {
                lastThrow = ticks;
            }
            return true;
        }
    }
}
