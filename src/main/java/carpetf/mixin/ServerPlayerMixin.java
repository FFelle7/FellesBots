package carpetf.mixin;

import net.minecraft.stats.Stat;
import carpetf.bot.BotManager;
import carpetf.bot.FakePlayer;
import carpetf.bot.NormalWorld;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.portal.TeleportTransition;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    /**
     * Every tick a player's open menu compares each slot with what its client last saw and sends the
     * changes. Bots have no client to keep in sync, so they skip it.
     */
    @WrapWithCondition(
        method = "tick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;broadcastChanges()V")
    )
    private boolean carpetf$botsSkipMenuSync(AbstractContainerMenu menu) {
        return !((Object) this instanceof FakePlayer);
    }

    @Inject(method = "awardStat", at = @At("HEAD"))
    private void carpetf$countUsed(Stat<?> stat, int amount, CallbackInfo ci) {
        BotManager.used((ServerPlayer) (Object) this, stat, amount);
    }

    /** Remembers where a player came from before they cross into the normal world, whatever moves them. */
    @WrapMethod(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;")
    private ServerPlayer carpetf$trackNormalWorld(TeleportTransition transition, Operation<ServerPlayer> original) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        ServerLevel from = player.level();
        NormalWorld.beforeTeleport(player, transition.newLevel());
        ServerPlayer result = original.call(transition);
        NormalWorld.afterTeleport(player, from);
        return result;
    }
}
