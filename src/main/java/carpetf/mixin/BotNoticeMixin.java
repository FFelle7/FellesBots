package carpetf.mixin;

import carpetf.bot.BotNotices;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Bot joined/left the game" goes only to players who asked for it (see BotNotices). */
@Mixin(PlayerList.class)
public abstract class BotNoticeMixin {
    @Shadow @Final private MinecraftServer server;

    @Inject(method = "broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V", at = @At("HEAD"), cancellable = true)
    private void carpetf$quietBots(Component message, boolean overlay, CallbackInfo ci) {
        if (!overlay && BotNotices.intercept(server, message)) ci.cancel();
    }
}
