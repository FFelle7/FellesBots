package carpetf.mixin;

import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(ExperienceOrb.class)
public abstract class ExperienceOrbMixin {
    @ModifyConstant(method = "tick", constant = @Constant(intValue = 6000), require = 1)
    private int carpetf$orbLifetime(int vanillaLifetime) {
        return 15 * 20;
    }
}
