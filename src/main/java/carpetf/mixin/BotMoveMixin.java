package carpetf.mixin;

import carpetf.bot.FakePlayer;
import carpetf.bot.PlayerGrid;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every way a bot can move (walking, knockback, pistons, teleports) ends here, so the grid is never out of date. */
@Mixin(Entity.class)
public abstract class BotMoveMixin {
    @Inject(method = "setPosRaw", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/entity/EntityInLevelCallback;onMove()V"))
    private void carpetf$keepGridCurrent(double x, double y, double z, CallbackInfo ci) {
        if ((Object) this instanceof FakePlayer bot) PlayerGrid.syncBotPosition(bot);
    }
}
