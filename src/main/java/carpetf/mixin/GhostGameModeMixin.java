package carpetf.mixin;

import carpetf.spectate.Ghosts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import carpetf.spectate.ItemHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/** Special items (ghost menu, revive beacon) on right click; ghosts never use blocks. */
@Mixin(ServerPlayerGameMode.class)
public abstract class GhostGameModeMixin {
    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void carpetf$specialItem(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (ItemHooks.use(player, stack)) cir.setReturnValue(InteractionResult.SUCCESS);
        else if (Ghosts.is(player)) cir.setReturnValue(InteractionResult.FAIL);
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void carpetf$ghostTouchesNothing(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if (Ghosts.is(player)) {
            ItemHooks.use(player, stack);
            cir.setReturnValue(InteractionResult.FAIL);
        } else if (ItemHooks.isSpecial(stack) && ItemHooks.use(player, stack)) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }
}
