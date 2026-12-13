package carpetf.mixin;

import carpetf.zone.Zones;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No placing blocks outside the zone or above its ceiling (bots place through here without {@code mayInteract}). */
@Mixin(BlockItem.class)
public abstract class ZoneBlockItemMixin {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void carpetf$zoneLimits(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (context.getPlayer() != null && !context.getLevel().isClientSide()
            && !Zones.mayBuild(context.getPlayer(), context.getClickedPos())) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }
}
