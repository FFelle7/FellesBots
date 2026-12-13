package carpetf.mixin;

import carpetf.bot.PlacedBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers blocks players and bots place, so bots can clean up fight debris later. */
@Mixin(BlockItem.class)
public abstract class BlockItemMixin {
    @Inject(method = "placeBlock", at = @At("RETURN"))
    private void carpetf$recordPlaced(BlockPlaceContext context, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            PlacedBlocks.record(context.getPlayer(), context.getLevel(), context.getClickedPos(), state.getBlock());
            carpetf.bot.Royale.placed(context.getLevel(), context.getClickedPos());
        }
    }
}
