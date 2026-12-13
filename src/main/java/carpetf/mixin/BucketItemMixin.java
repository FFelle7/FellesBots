package carpetf.mixin;

import carpetf.bot.PlacedBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers water and lava players and bots pour, so bots can scoop it back up later. */
@Mixin(BucketItem.class)
public abstract class BucketItemMixin {
    @Inject(method = "emptyContents", at = @At("RETURN"))
    private void carpetf$recordPoured(LivingEntity user, Level level, BlockPos pos, BlockHitResult hit,
                                      CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            PlacedBlocks.record(user, level, pos, null);
        }
    }
}
