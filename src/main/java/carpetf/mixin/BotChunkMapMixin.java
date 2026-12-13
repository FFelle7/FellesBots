package carpetf.mixin;

import carpetf.bot.BotChunks;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rift Royale bots don't get vanilla's view-distance player ticket; BotChunks gives them a small one (1.1.8). */
@Mixin(ChunkMap.class)
public abstract class BotChunkMapMixin {
    @Inject(method = "skipPlayer", at = @At("HEAD"), cancellable = true)
    private void carpetf$lightBots(ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (BotChunks.light(player)) cir.setReturnValue(true);
    }
}
