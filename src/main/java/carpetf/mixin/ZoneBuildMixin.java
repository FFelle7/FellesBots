package carpetf.mixin;

import carpetf.zone.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Players can't break or place blocks outside their zone, above its ceiling or in its protected floor base (mining,
 * placing, buckets all ask {@code mayInteract}).
 */
@Mixin(ServerLevel.class)
public abstract class ZoneBuildMixin {
    @Inject(method = "mayInteract", at = @At("HEAD"), cancellable = true)
    private void carpetf$zoneLimits(Entity entity, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!Zones.mayBuild(entity, pos)) cir.setReturnValue(false);
    }
}
