package carpetf.mixin;

import carpetf.bot.BotManager;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Bot fights leave hundreds of orbs, so they vanish after 15 seconds while there are bots. Without bots, and on a
 * client (where the server decides), orbs last as long as in vanilla.
 */
@Mixin(ExperienceOrb.class)
public abstract class ExperienceOrbMixin {
    @ModifyConstant(method = "tick", constant = @Constant(intValue = 6000), require = 1)
    private int carpetf$orbLifetime(int vanillaLifetime) {
        ExperienceOrb orb = (ExperienceOrb) (Object) this;
        return !orb.level().isClientSide() && BotManager.hasBots() ? 15 * 20 : vanillaLifetime;
    }
}
