package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import static carpetf.bot.ItemKinds.COBWEB;

/**
 * Cobwebs on the target's feet so it can't escape combos (T4+). Placing one means switching to it and flicking the
 * crosshair down to the block under the target, so a target that keeps moving is hard to web for worse players.
 */
final class Traps {
    private static final double MIN_DIST = 1.2;
    private static final double MAX_DIST = 3.8;

    private final BotBrain brain;
    private final FakePlayer bot;

    Traps(BotBrain brain) {
        this.brain = brain;
        this.bot = brain.bot;
    }

    /** @return true if it started placing a web, or getting rid of one */
    boolean trap(ServerPlayer target, Skill skill) {
        if (brain.webPlay.drain(target, skill) || brain.webPlay.hop(target, skill) || cutBubble(target, skill)) {
            return true;
        }
        double dist = bot.distanceTo(target);
        // An eater crawls and can't block: a web on its feet turns the rest of the apple into a crit chain.
        boolean punish = skill.knows(Technique.PUNISH_WEB) && !Experiments.on(bot, "nopunishweb")
            && target.isUsingItem() && !target.isBlocking() && brain.ready("punish web");
        // Shield just disabled by its axe: web them now, while they can't block the follow-up (stun-webbing).
        net.minecraft.world.item.ItemStack offhand = target.getOffhandItem();
        boolean stunned = ItemKinds.isShield(offhand) && target.getCooldowns().isOnCooldown(offhand);
        punish |= skill.knows(Technique.STUN_WEB) && !Experiments.on(bot, "nostunweb") && stunned && brain.ready("punish web");
        // Hit into a wall: a web there holds them for the crit chain.
        punish |= skill.knows(Technique.WALL_COMBO) && !Experiments.on(bot, "nowall") && brain.webPlay.pinned(target)
            && brain.ready("punish web");
        // Totem just popped: one web now and the crits finish it.
        punish |= brain.popWindow(skill) && brain.ready("punish web");
        // 1.1.5: a web "whenever it's ready" cost more than it gained (dia-v2 ablation: T2 without webs beat T2 with them
        // 18-2): placing one swaps off the sword (resetting its charge) and spends half a second. With the tactical layer
        // it webs only in a punish window, or to finish a low opponent while its own swing is ready.
        // Measured further: context webs (punish windows, low opponent) still lost 40% to routine webbing, while no
        // offensive webs at all beat routine webbing 73% (T1-T3). So with the tactical layer it places none; getting out
        // of webs (drain, hop, cut) stays. "webanytime" brings the old routine back for tests.
        // Beginners (mastery under 0.5: T5, T4) keep spamming webs: a believable habit, and the measured mistake.
        boolean webs = !TacticalLayer.enabled(bot) || Experiments.on(bot, "webanytime") || skill.mastery < 0.5f;
        if (!webs) {
            // 1.1.6 context webs (T3+): only where it can see one pays. (a) It's low and they're closing in: a web on
            // them buys room to back off and heal. (b) They're low (as far as it can tell) and backing away: a web
            // stops the escape for the follow-up.
            String why = contextWeb(target, skill, dist);
            String how;
            if (why == null || Experiments.on(bot, "nocontextweb") || !skill.knows(Technique.COBWEB) || !target.onGround()
                || !brain.ready("web") || dist < MIN_DIST || dist > MAX_DIST || (how = how(target, skill)) == null) {
                return false;
            }
            brain.cooldown("web", skill.cooldown(60));
            Experiments.count(bot, "t web " + why);
            DebugLog.note(bot, "web: " + why);
            startWeb(target, skill, how);
            return true;
        }
        String how;
        if (!skill.knows(Technique.COBWEB) || !target.onGround() || !(brain.ready("web") || punish) || dist < MIN_DIST || dist > MAX_DIST
            || (how = how(target, skill)) == null) {
            return false;
        }
        if (punish) {
            brain.cooldown("punish web", skill.cooldown(40));
            Experiments.count(bot, "punish web");
        }
        brain.cooldown("web", skill.cooldown(80));
        startWeb(target, skill, how);
        return true;
    }

    /**
     * How a web can go on the target now: "feet" (on the ground at its feet), "plate" (it stands in water, where a web
     * washes away: a pressure plate on its feet first, the web on top of it), or null.
     */
    private @org.jspecify.annotations.Nullable String how(ServerPlayer target, Skill skill) {
        if (webSpot(target) != null) {
            return brain.hands.ready(COBWEB) ? "feet" : null;
        }
        BlockPos feet = plateSpot(target);
        if (feet == null || !skill.knows(Technique.PLATE_WEB) || Experiments.on(bot, "noplateweb") || !brain.hands.ready(COBWEB)) {
            return null;
        }
        return isPlate(bot.level(), feet) || brain.hands.ready(ItemKinds.PRESSURE_PLATE) ? "plate" : null;
    }

    private void startWeb(ServerPlayer target, Skill skill, String how) {
        int timeout = 6 + skill.reactionTicks + skill.switchTicks;
        if (how.equals("plate")) {
            Experiments.count(bot, "plate web");
            DebugLog.note(bot, "plate web");
            brain.start(new PlateWeb(target, timeout));
            return;
        }
        brain.start(UseItem.placeAt(brain, COBWEB, timeout, null,
            () -> bot.distanceTo(target) <= BotHands.BLOCK_REACH && target.isAlive() ? webSpot(target) : null));
    }

    /** The target's feet, if it stands in water (or already on a plate) on solid ground with room for a web above. */
    private @org.jspecify.annotations.Nullable BlockPos plateSpot(ServerPlayer target) {
        Level level = bot.level();
        BlockPos feet = target.blockPosition();
        BlockPos head = feet.above();
        boolean base = level.getBlockState(feet).is(net.minecraft.world.level.block.Blocks.WATER) || isPlate(level, feet);
        return base && BotWorld.solidTop(level, feet.below()) && BotWorld.isFree(level, head) && !BotWorld.isWeb(level, head)
            ? feet : null;
    }

    private static boolean isPlate(Level level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.BasePressurePlateBlock;
    }

    /**
     * A pressure plate on the target's feet (clicking the ground through the water), then a cobweb on top of the plate:
     * it lands at head height, and the plate keeps the water off it. Two item switches and two aims, so it takes longer
     * than a plain web, and a target that steps off the spot makes it fail.
     */
    private final class PlateWeb implements BotAction {
        private final ServerPlayer target;
        private final BlockPos feet;
        private final int timeout;
        private BotAction step;
        private boolean webbing;

        PlateWeb(ServerPlayer target, int timeout) {
            this.target = target;
            this.feet = target.blockPosition();
            this.timeout = timeout;
            this.webbing = isPlate(bot.level(), feet);
            this.step = webbing ? web() : plate();
        }

        private boolean stillThere() {
            return target.isAlive() && target.blockPosition().equals(feet) && bot.distanceTo(target) <= BotHands.BLOCK_REACH;
        }

        private UseItem plate() {
            return UseItem.placeAt(brain, ItemKinds.PRESSURE_PLATE, timeout, null,
                () -> stillThere() && bot.level().getBlockState(feet).is(net.minecraft.world.level.block.Blocks.WATER) ? feet : null);
        }

        private UseItem web() {
            BlockPos head = feet.above();
            return new UseItem(brain, COBWEB, timeout, null, (skill, ready) -> {
                if (!stillThere() || !isPlate(bot.level(), feet) || !BotWorld.isFree(bot.level(), head)) {
                    return UseItem.Step.FAILED;
                }
                // The plate's top face, a hair above the ground (lower still while something stands on it).
                brain.aim.lookAt(new net.minecraft.world.phys.Vec3(feet.getX() + 0.5, feet.getY() + 0.02, feet.getZ() + 0.5), skill);
                return ready && brain.hands.placeAt(head) ? UseItem.Step.DONE : UseItem.Step.AIMING;
            });
        }

        @Override
        public boolean tick() {
            if (step.tick()) {
                return true;
            }
            if (!webbing && isPlate(bot.level(), feet)) {
                webbing = true;
                Experiments.count(bot, "plate placed");
                step = web();
                return true;
            }
            if (webbing && BotWorld.isWeb(bot.level(), feet.above())) {
                Experiments.count(bot, "plate web placed");
            }
            return false;
        }

        @Override
        public void cancel() {
            step.cancel();
        }
    }

    /**
     * The target sits in cobwebs up to its head, where no click gets through: cut the head web with the sword (a few
     * ticks) and leave the one on its feet, so it's still stuck when the crits come. @return true if it started
     */
    private boolean cutBubble(ServerPlayer target, Skill skill) {
        BlockPos head = target.blockPosition().above();
        if (!skill.knows(Technique.CUT_BUBBLE) || Experiments.on(bot, "nocut") || !BotWorld.isWeb(bot.level(), head)
            || !bot.isWithinBlockInteractionRange(head, 0) || !brain.noticed("bubble", true, skill)) {
            return false;
        }
        Experiments.count(bot, "cut bubble");
        brain.start(new MineBlock(brain, head));
        return true;
    }

    private @org.jspecify.annotations.Nullable String contextWeb(ServerPlayer target, Skill skill, double dist) {
        Perception.Seen seen = brain.perception.seen(skill.reactionTicks);
        if (seen == null) return null;
        net.minecraft.world.phys.Vec3 toMe = bot.position().subtract(seen.pos()).multiply(1, 0, 1);
        if (toMe.lengthSqr() < 1.0E-4) return null;
        double closing = seen.velocity().multiply(1, 0, 1).dot(toMe.normalize());
        float hp = bot.getHealth() + bot.getAbsorptionAmount();
        if (hp <= skill.healBelow + 2 && closing > 0.1 && brain.survival.canHeal()) return "to heal";
        if (brain.model.health() <= 8 && closing < -0.1) return "trap fleeing";
        return null;
    }

    /** The target's feet, if a web can go there. */
    private BlockPos webSpot(ServerPlayer target) {
        Level level = bot.level();
        BlockPos feet = target.blockPosition();
        return !BotWorld.isWeb(level, feet) && BotWorld.isFree(level, feet) && BotWorld.solidTop(level, feet.below())
            ? feet : null;
    }
}
