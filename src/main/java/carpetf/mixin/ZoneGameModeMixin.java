package carpetf.mixin;

import carpetf.zone.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Bots break blocks through {@code destroyBlock} directly (no {@code mayInteract}), so the zone rule is checked here too. */
@Mixin(ServerPlayerGameMode.class)
public abstract class ZoneGameModeMixin {
    @Shadow @Final protected ServerPlayer player;

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void carpetf$zoneLimits(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!Zones.mayBuild(player, pos)) cir.setReturnValue(false);
    }
}
