package carpetf.mixin;

import carpetf.spectate.Ghosts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.entity.LivingEntity;

@Mixin(LivingEntity.class)
public abstract class GhostLivingMixin {
    @Inject(method = "isPushable", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostsNotPushed(CallbackInfoReturnable<Boolean> cir) {
        if (Ghosts.is((LivingEntity) (Object) this)) cir.setReturnValue(false);
    }
}
