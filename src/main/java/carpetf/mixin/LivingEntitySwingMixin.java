package carpetf.mixin;

import carpetf.bot.SwingTracker;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers when an entity last swung its arm, which everyone around can see. */
@Mixin(LivingEntity.class)
public abstract class LivingEntitySwingMixin implements SwingTracker {
    @Unique
    private int carpetf$swungAt = -1000;

    @Inject(method = "swing(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/component/SwingAnimation;Z)Z",
        at = @At("HEAD"))
    private void carpetf$rememberSwing(InteractionHand hand, SwingAnimation animation, boolean updateSelf,
                                       CallbackInfoReturnable<Boolean> cir) {
        if (hand == InteractionHand.MAIN_HAND) {
            carpetf$swungAt = ((Entity) (Object) this).tickCount;
        }
    }

    @Override
    public int carpetf$ticksSinceSwing() {
        return ((Entity) (Object) this).tickCount - carpetf$swungAt;
    }
}
