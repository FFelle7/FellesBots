package carpetf.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** In a map Rift Royale players can't break the ground, only blocks fighters placed (1.1.8 playtest). */
@Mixin(ServerPlayerGameMode.class)
public abstract class RoyaleBreakMixin {
    @Shadow @Final protected ServerPlayer player;

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void carpetf$protectGround(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!carpetf.bot.Royale.mayBreak(player, pos)) cir.setReturnValue(false);
    }
}
