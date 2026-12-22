package carpetf.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(PlayerList.class)
public interface PlayerListInvoker {
    /** Writes this player's data to disk now, as an autosave would. */
    @Invoker("save")
    void carpetf$save(ServerPlayer player);
}
