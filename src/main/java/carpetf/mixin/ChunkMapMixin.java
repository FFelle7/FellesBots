package carpetf.mixin;

import carpetf.bot.FakePlayer;
import carpetf.bot.MobCap;
import carpetf.bot.Modes;
import carpetf.bot.SpawnCrowd;
import com.google.common.collect.ImmutableList;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Natural mob spawning runs in every chunk near a player. Hundreds of arena bots spread over a big area
 * made that a quarter of the server tick (and slimes joined the fight), so arena bots don't count.
 *
 * <p>Caches the per-tick list of spawning-eligible players (keyed by {@code gameTime}, {@link Modes#revision()},
 * and {@code playerMap.getAllPlayers().size()}) so {@code anyPlayerCloseEnoughForSpawningInternal} and
 * {@code getPlayersCloseForSpawning} only inspect eligible players across the ~2,000 loaded chunks per tick.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin implements SpawnCrowd {
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private PlayerMap playerMap;

    @Shadow
    public abstract DistanceManager getDistanceManager();

    @Shadow
    protected abstract boolean playerIsCloseEnoughForSpawning(ServerPlayer player, ChunkPos pos);

    @Unique private long carpetf$spawnListTick = Long.MIN_VALUE;
    @Unique private int carpetf$spawnListModesRev = -1;
    @Unique private int carpetf$spawnListAllSize = -1;
    @Unique private final ArrayList<ServerPlayer> carpetf$spawningPlayers = new ArrayList<>(8);

    @Unique
    private ArrayList<ServerPlayer> carpetf$eligibleSpawningPlayers() {
        Set<ServerPlayer> all = this.playerMap.getAllPlayers();
        long tick = this.level.getGameTime();
        int rev = Modes.revision();
        int size = all.size();
        if (this.carpetf$spawnListTick != tick
                || this.carpetf$spawnListModesRev != rev
                || this.carpetf$spawnListAllSize != size) {
            this.carpetf$spawningPlayers.clear();
            for (ServerPlayer p : all) {
                if (!(p instanceof FakePlayer bot) || bot.spawnsMobs()) {
                    this.carpetf$spawningPlayers.add(p);
                }
            }
            this.carpetf$spawnListTick = tick;
            this.carpetf$spawnListModesRev = rev;
            this.carpetf$spawnListAllSize = size;
        }
        return this.carpetf$spawningPlayers;
    }

    @Override
    public @Nullable MobCap carpetf$mobCap() {
        if (this.playerMap.getAllPlayers().size() < 16) return null;
        ArrayList<ServerPlayer> eligible = this.carpetf$eligibleSpawningPlayers();
        int count = 0;
        double[] x = new double[eligible.size()], z = new double[eligible.size()];
        for (int i = 0, n = eligible.size(); i < n; i++) {
            ServerPlayer p = eligible.get(i);
            if (p.isSpectator()) continue;
            x[count] = p.getX();
            z[count++] = p.getZ();
        }
        return new MobCap(x, z, count, MobCategory.values().length);
    }

    @Override
    public boolean carpetf$mayHavePlayers(ChunkPos pos) {
        return this.getDistanceManager().hasPlayersNearby(pos.pack()).toBoolean(true);
    }

    @Inject(method = "playerIsCloseEnoughForSpawning", at = @At("HEAD"), cancellable = true)
    private void carpetf$arenaBotsSpawnNoMobs(ServerPlayer player, ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (player instanceof FakePlayer bot && !bot.spawnsMobs()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "anyPlayerCloseEnoughForSpawningInternal", at = @At("HEAD"), cancellable = true)
    private void carpetf$fastAnySpawningPlayer(ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (this.playerMap.getAllPlayers().size() < 16) {
            return;
        }
        ArrayList<ServerPlayer> eligible = this.carpetf$eligibleSpawningPlayers();
        for (int i = 0, n = eligible.size(); i < n; i++) {
            if (this.playerIsCloseEnoughForSpawning(eligible.get(i), pos)) {
                cir.setReturnValue(true);
                return;
            }
        }
        cir.setReturnValue(false);
    }

    @Inject(method = "getPlayersCloseForSpawning", at = @At("HEAD"), cancellable = true)
    private void carpetf$fastPlayersCloseForSpawning(ChunkPos pos, CallbackInfoReturnable<List<ServerPlayer>> cir) {
        if (this.playerMap.getAllPlayers().size() < 16) {
            return;
        }
        ArrayList<ServerPlayer> eligible = this.carpetf$eligibleSpawningPlayers();
        if (eligible.isEmpty()) {
            cir.setReturnValue(List.of());
            return;
        }
        ImmutableList.Builder<ServerPlayer> builder = null;
        for (int i = 0, n = eligible.size(); i < n; i++) {
            ServerPlayer p = eligible.get(i);
            if (this.playerIsCloseEnoughForSpawning(p, pos)) {
                if (builder == null) {
                    builder = ImmutableList.builder();
                }
                builder.add(p);
            }
        }
        cir.setReturnValue(builder == null ? List.of() : builder.build());
    }
}
