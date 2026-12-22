package carpetf.mixin;

import carpetf.bot.FakePlayer;
import net.minecraft.advancements.triggers.SimpleCriterionTrigger;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Predicate;

/**
 * Bots don't work towards advancements. Every item in a kit and every pickup was checked against all of them, which
 * made up most of the cost of spawning a bot.
 */
@Mixin(SimpleCriterionTrigger.class)
public abstract class BotAdvancementMixin {
    @Inject(method = "trigger(Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Predicate;)V", at = @At("HEAD"), cancellable = true)
    private void carpetf$notForBots(ServerPlayer player, Predicate<?> matches, CallbackInfo ci) {
        if (player instanceof FakePlayer) ci.cancel();
    }
}
