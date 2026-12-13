package carpetf.bot;

import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * The raid form of the Final Boss: one bot built to beat a whole party. Every tier plays by a player's rules; this form
 * is the exception and gets more than a player would: much more health, a longer arm, a firm stance against knockback,
 * quicker feet, harder hits and wounds that close by themselves. It plays the Boss tier's perfect game on top. A mode
 * switches it on for its own boss.
 *
 * <p>The numbers are measured with {@code CARPETF_TEST="dia-v2+mace:boss+champion-2boss"} (see the README).
 */
public final class Champion {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("carpetf", "champion");

    /**
     * @param healthPerChallenger extra health for each challenger, on top of a player's 20
     * @param reach               extra blocks of melee reach
     * @param knockbackResistance share of knockback it ignores
     * @param speed               how much faster it moves (0.2 = 20%)
     * @param damage              how much harder it hits
     * @param regeneration        regeneration level (0 = none)
     * @param resistance          damage resistance level (0 = none)
     */
    public record Form(double healthPerChallenger, double reach, double knockbackResistance, double speed, double damage,
                       int regeneration, int resistance) {
    }

    /**
     * What Fight the Final Boss uses. Measured on dia-v2 with maces against two Tier Boss bots: the plain Boss won
     * 0 of 24, gentler numbers 25-38%, 45/1.0/0.8/0.2/0.8/2/1 won 15 of 16 and these won 16 of 16.
     */
    public static final Form RAID = new Form(60, 1.25, 0.9, 0.3, 1.0, 3, 2);

    private Champion() {
    }

    /** The raid boss's full health against {@code challengers} players. */
    public static float maxHealth(int challengers) {
        return (float) (20 + RAID.healthPerChallenger() * clamp(challengers));
    }

    /** Switches the raid form on for this body (it lasts until the bot is removed) and fills its health. */
    public static void empower(FakePlayer bot, int challengers) {
        empower(bot, challengers, RAID);
    }

    /** As above with other numbers (tournaments compare them). */
    public static void empower(FakePlayer bot, int challengers, Form form) {
        set(bot, Attributes.MAX_HEALTH, form.healthPerChallenger() * clamp(challengers), AttributeModifier.Operation.ADD_VALUE);
        set(bot, Attributes.ENTITY_INTERACTION_RANGE, form.reach(), AttributeModifier.Operation.ADD_VALUE);
        set(bot, Attributes.KNOCKBACK_RESISTANCE, form.knockbackResistance(), AttributeModifier.Operation.ADD_VALUE);
        set(bot, Attributes.MOVEMENT_SPEED, form.speed(), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        set(bot, Attributes.ATTACK_DAMAGE, form.damage(), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        effect(bot, MobEffects.REGENERATION, form.regeneration());
        effect(bot, MobEffects.RESISTANCE, form.resistance());
        bot.setHealth(bot.getMaxHealth());
    }

    /** At least a duel's worth, and not endless against a crowd. */
    private static int clamp(int challengers) {
        return Math.clamp(challengers, 1, 8);
    }

    private static void set(FakePlayer bot, Holder<Attribute> attribute, double amount, AttributeModifier.Operation operation) {
        AttributeInstance instance = bot.getAttribute(attribute);
        if (instance != null) instance.addOrUpdateTransientModifier(new AttributeModifier(ID, amount, operation));
    }

    private static void effect(FakePlayer bot, Holder<MobEffect> effect, int level) {
        if (level > 0) bot.addEffect(new MobEffectInstance(effect, MobEffectInstance.INFINITE_DURATION, level - 1, false, false));
    }
}
