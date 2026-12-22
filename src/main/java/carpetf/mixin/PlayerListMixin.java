package carpetf.mixin;

import carpetf.bot.BotManager;
import carpetf.bot.FakePlayer;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserNameToIdResolver;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A player leaving mid-duel gets their own items back before their data is saved, not the kit.
 * Also skips iterating {@link FakePlayer}s during {@link PlayerList#broadcast} because every bot uses
 * {@code FakeConnection}, whose {@code send()} is a strict no-op.
 * Bots leave nothing behind on disk: a bot shares its name-based id with an offline-mode player of the same name.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Shadow @Final private List<ServerPlayer> players;

    @Unique private final ArrayList<ServerPlayer> carpetf$realPlayers = new ArrayList<>(4);
    @Unique private int carpetf$lastPlayersSize = -1;
    @Unique private boolean carpetf$realDirty = true;

    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    private void carpetf$dirtyRealOnJoin(CallbackInfo ci) {
        this.carpetf$realDirty = true;
    }

    /** A respawn swaps the player object without changing how many there are, so the size check can't notice it. */
    @Inject(method = "respawn", at = @At("RETURN"))
    private void carpetf$dirtyRealOnRespawn(CallbackInfoReturnable<ServerPlayer> cir) {
        this.carpetf$realDirty = true;
    }

    /**
     * Vanilla would write the bot's kit, position, statistics and advancements over the files of the player with that
     * name on an offline-mode server (their inventory would be gone), three files per bot each time.
     */
    @Inject(method = "save", at = @At("HEAD"), cancellable = true)
    private void carpetf$neverSaveBots(ServerPlayer player, CallbackInfo ci) {
        if (player instanceof FakePlayer) ci.cancel();
    }

    /** Else /op, /ban and /whitelist would find the bot's id for a real player's name, also after the bot is gone. */
    @WrapWithCondition(
            method = "placeNewPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/UserNameToIdResolver;add(Lnet/minecraft/server/players/NameAndId;)V"))
    private boolean carpetf$keepBotsOutOfNameCache(UserNameToIdResolver cache, NameAndId who, @Local(argsOnly = true) ServerPlayer player) {
        return !(player instanceof FakePlayer);
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void carpetf$endDuelOnLeave(ServerPlayer player, CallbackInfo ci) {
        this.carpetf$realDirty = true;
        carpetf.bot.Royale.onPlayerLeave(player);
        carpetf.spectate.Ghosts.onLeave(player);
        BotManager.onPlayerLeave(player);
    }

    @Inject(method = "removeAll", at = @At("HEAD"))
    private void carpetf$clearRealOnStop(CallbackInfo ci) {
        this.carpetf$realPlayers.clear();
        this.carpetf$lastPlayersSize = -1;
        this.carpetf$realDirty = true;
    }

    @Inject(
            method = "broadcast(Lnet/minecraft/world/entity/player/Player;DDDDLnet/minecraft/resources/ResourceKey;Lnet/minecraft/network/protocol/Packet;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void carpetf$skipBotsOnBroadcast(
            @Nullable Player except, double x, double y, double z, double distance,
            ResourceKey<Level> dimension, Packet<?> packet, CallbackInfo ci) {
        int size = this.players.size();
        if (size < 16) {
            return;
        }
        if (this.carpetf$realDirty || this.carpetf$lastPlayersSize != size) {
            this.carpetf$realPlayers.clear();
            for (int i = 0; i < size; i++) {
                ServerPlayer p = this.players.get(i);
                if (!(p instanceof FakePlayer)) {
                    this.carpetf$realPlayers.add(p);
                }
            }
            this.carpetf$lastPlayersSize = size;
            this.carpetf$realDirty = false;
        }
        double distSq = distance * distance;
        ArrayList<ServerPlayer> real = this.carpetf$realPlayers;
        for (int i = 0, n = real.size(); i < n; i++) {
            ServerPlayer p = real.get(i);
            if (p != except && p.level().dimension() == dimension) {
                double dx = x - p.getX();
                double dy = y - p.getY();
                double dz = z - p.getZ();
                if (dx * dx + dy * dy + dz * dz < distSq) {
                    p.connection.send(packet);
                }
            }
        }
        ci.cancel();
    }
}
