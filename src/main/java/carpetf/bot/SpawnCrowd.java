package carpetf.bot;

import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/** What ChunkMapMixin tells LocalMobCapMixin about the players mobs spawn around. */
public interface SpawnCrowd {
    /** Fresh counts for one tick of spawning, or null with few players (the game's own code runs then). */
    @Nullable MobCap carpetf$mobCap();

    /** False if the game already knows that nobody is near this chunk. */
    boolean carpetf$mayHavePlayers(ChunkPos pos);
}
