package carpetf.mixin;

import carpetf.bot.BotManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A player leaving mid-duel gets their own items back before their data is saved, not the kit. */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void carpetf$endDuelOnLeave(ServerPlayer player, CallbackInfo ci) {
        carpetf.bot.Royale.onPlayerLeave(player);
        carpetf.spectate.Ghosts.onLeave(player);
        BotManager.onPlayerLeave(player);
    }
}
