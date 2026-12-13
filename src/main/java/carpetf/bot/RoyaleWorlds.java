package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Where a map-mode Rift Royale is held (1.1.8): a fresh piece of a world made for it, ringed by a mountain at the
 * border. The PvP mod provides this (its royale dimensions); without it a map Royale falls back to the old venue.
 */
public interface RoyaleWorlds {
    /** The world to hold it in: Riftlands terrain, or vanilla terrain. Null if there is none. */
    @Nullable ServerLevel level(boolean relief);

    /** A centre nobody has used yet, with room for a map of this width (plus its mountain ring). */
    BlockPos freshCentre(ServerLevel level, int size);

    /** Called once the arena's centre is fixed, before any of its chunks are generated (to raise the mountain ring). */
    void prepare(ServerLevel level, BlockPos centre, int size);

    /**
     * A map of this size that is already generated (its mountain ring included), taken for this match; null if none is
     * ready. With one, the match starts on finished terrain instead of generating the map while everyone plays.
     */
    default @Nullable BlockPos readyCentre(ServerLevel level, int size) {
        return null;
    }

    /** Whether {@link #freshCentre} is the exact centre to use (no search for flat ground near it). */
    default boolean exactCentre() {
        return false;
    }

    /** The match is over; the area is never used again. */
    void finished(ServerLevel level, BlockPos centre, int size);
}
