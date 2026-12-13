package carpetf.bot;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

import static carpetf.bot.ItemKinds.WIND_CHARGE;

/**
 * The elytra mace (T0+): a wind charge launch, the elytra on from the hotbar mid-air, rockets up high, a glide over
 * the target, a steep dive, the chestplate back on a moment before impact (a smash doesn't count while gliding),
 * and a smash with the whole dive behind it. Everything is a normal player input: right-clicking armor from the
 * hotbar swaps it, rockets boost along the look direction.
 */
final class ElytraDive implements BotAction {
    private enum Phase { TAKEOFF, EQUIP, CLIMB, CRUISE, DIVE, SMASH }

    static final Predicate<ItemStack> ELYTRA = s -> s.has(DataComponents.GLIDER);
    static final Predicate<ItemStack> ROCKET = ItemKinds.is(Items.FIREWORK_ROCKET);
    static final Predicate<ItemStack> CHESTPLATE = s -> !s.has(DataComponents.GLIDER)
        && s.has(DataComponents.EQUIPPABLE) && s.get(DataComponents.EQUIPPABLE).slot() == EquipmentSlot.CHEST;
    private static final int MAX_TICKS = 300;
    private static final int ROCKET_EVERY = 25;

    private final BotBrain brain;
    private final MaceCombat mace;
    private final FakePlayer bot;
    private final ServerPlayer target;
    private Phase phase = Phase.TAKEOFF;
    private int ticks;
    private int thrownAt = -1;
    private int lastRocket = -ROCKET_EVERY;
    /** How high above the target it climbs: the boss goes higher. */
    private final double altitude;

    ElytraDive(BotBrain brain, MaceCombat mace, ServerPlayer target) {
        this.brain = brain;
        this.mace = mace;
        this.bot = brain.bot;
        this.target = target;
        this.altitude = bot.skill().perfect() ? 24 : 18;
    }

    /** Elytra, rockets and a chestplate to swap back to, all on the hotbar (else they're asked for at the next refill). */
    static boolean ready(BotBrain brain) {
        boolean elytra = brain.hands.ready(ELYTRA);
        boolean rockets = brain.hands.ready(ROCKET);
        return elytra && rockets && CHESTPLATE.test(brain.bot.getItemBySlot(EquipmentSlot.CHEST));
    }

    @Override
    public boolean tick() {
        Skill skill = bot.skill();
        if (++ticks > MAX_TICKS || !target.isAlive() || bot.isInWater()) {
            land();
            return false;
        }
        switch (phase) {
            case TAKEOFF -> takeOff(skill);
            case EQUIP -> equip(skill);
            case CLIMB -> climb(skill);
            case CRUISE -> cruise(skill);
            case DIVE -> dive(skill);
            case SMASH -> {
                if (bot.onGround()) {
                    land();
                    return false;
                }
                brain.hands.hold(mace.diveMace(skill));
                brain.aim.track(target, skill);
                mace.diveSmash(target, skill);
            }
        }
        if (phase != Phase.TAKEOFF && phase != Phase.SMASH && bot.onGround() && ticks > 10) {
            land();
            return false;
        }
        return true;
    }

    private void takeOff(Skill skill) {
        if (thrownAt < 0) {
            if (!bot.onGround()) {
                phase = Phase.EQUIP;
                return;
            }
            if (!brain.hands.onHotbar(WIND_CHARGE) || bot.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE))) {
                bot.setJumping(true);
                thrownAt = ticks;
                return;
            }
            boolean ready = brain.hands.hold(WIND_CHARGE);
            brain.aim.lookDown(skill);
            if (ready && bot.getXRot() >= 75f && brain.hands.use()) {
                thrownAt = ticks;
                bot.setJumping(true);
            }
            return;
        }
        if (!bot.onGround() && bot.getDeltaMovement().y > 0.2) {
            phase = Phase.EQUIP;
        } else if (ticks - thrownAt > 10) {
            // The launch fizzled: try again later.
            ticks = MAX_TICKS;
        }
    }

    private void equip(Skill skill) {
        if (!ELYTRA.test(bot.getItemBySlot(EquipmentSlot.CHEST))) {
            if (brain.hands.hold(ELYTRA)) {
                brain.hands.use();
            }
            return;
        }
        // Gliding starts once it's falling, with the jump key, like for a player.
        if (bot.isFallFlying()) {
            phase = Phase.CLIMB;
        } else if (bot.getDeltaMovement().y < 0.1) {
            bot.tryToStartFallFlying();
        }
    }

    private void climb(Skill skill) {
        Vec3 over = target.position().add(0, altitude, 0);
        brain.aim.turnTo(brain.hands.yawTo(over), -50f, skill);
        rocket();
        if (bot.getY() >= target.getY() + altitude) {
            phase = Phase.CRUISE;
        }
    }

    private void cruise(Skill skill) {
        Vec3 over = target.position().add(0, altitude, 0);
        brain.aim.lookAt(over, skill);
        double flat = brain.flatDistance(target);
        if (flat > altitude * 0.6 && bot.getDeltaMovement().length() < 1.2) {
            rocket();
        }
        if (flat <= Math.max(4, (bot.getY() - target.getY()) * 0.55)) {
            phase = Phase.DIVE;
        }
    }

    private void dive(Skill skill) {
        // Aim where the target will be when the dive gets there.
        double speed = Math.max(0.8, bot.getDeltaMovement().length());
        double eta = bot.distanceTo(target) / speed;
        Vec3 step = new Vec3(target.getX() - target.xo, 0, target.getZ() - target.zo);
        Vec3 at = target.position().add(0, target.getBbHeight() * 0.5, 0).add(step.scale(eta * skill.predict));
        brain.aim.lookAt(at, skill);
        brain.hands.hold(ROCKET);
        // A rocket into the dive for the boss: faster, so there's no time to react.
        if (skill.perfect() && bot.getXRot() > 45f && ticks - lastRocket > ROCKET_EVERY) {
            rocket();
        }
        // The chestplate goes back on a few blocks up: gliding cancels a smash, and it's still falling fast.
        double release = 3.5 + Math.abs(bot.getDeltaMovement().y) * 1.5;
        if (bot.getEyeY() - target.getEyeY() <= release && bot.distanceTo(target) <= release + 3) {
            if (brain.hands.holdNow(CHESTPLATE) && brain.hands.use()) {
                bot.stopFallFlying();
                brain.hands.holdNow(mace.diveMace(skill));
                phase = Phase.SMASH;
                mace.diveSmash(target, skill);
            }
        }
    }

    private void rocket() {
        if (ticks - lastRocket < ROCKET_EVERY || !bot.isFallFlying()) {
            return;
        }
        if (brain.hands.hold(ROCKET) && brain.hands.use()) {
            lastRocket = ticks;
        }
    }

    @Override
    public void cancel() {
        land();
    }

    /** Off the elytra and back into the chestplate (right-clicked from the hotbar, where the elytra swap left it). */
    private void land() {
        if (bot.isFallFlying()) {
            bot.stopFallFlying();
        }
        if (ELYTRA.test(bot.getItemBySlot(EquipmentSlot.CHEST))) {
            if (brain.hands.holdNow(CHESTPLATE)) {
                brain.hands.use();
            } else {
                brain.hands.want(CHESTPLATE);
            }
        }
    }
}
