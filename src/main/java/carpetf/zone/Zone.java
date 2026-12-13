package carpetf.zone;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * A square area players (and bots) can't leave: an arena, the spawn, a Rift Royale. It has its own world border that
 * only its members see and collide with (other players keep theirs), so any number of zones can run side by side in
 * one dimension. Hard limits are kept by {@link Zones}: walking, pearls, chorus fruit, vehicles, portals, spectating
 * and building outside it are all stopped there.
 */
public final class Zone {
    private final String name;
    private final ServerLevel level;
    private final double centerX, centerZ;
    /** The hard box's half width: nobody gets outside it, whatever the border is doing. */
    private final double half;
    private final WorldBorder border = new WorldBorder();
    private int minY;
    private int buildMaxY;
    private int protectedBelowY;
    private boolean storm;
    private @Nullable Consumer<ServerPlayer> onEscape;

    /**
     * @param size the side length of the square, in blocks; the border sits on its edges
     */
    public Zone(String name, ServerLevel level, double centerX, double centerZ, double size) {
        this.name = name;
        this.level = level;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.half = size / 2;
        this.minY = level.getMinY() - 64;
        this.buildMaxY = level.getMaxY() + 1;
        this.protectedBelowY = level.getMinY();
        border.setCenter(centerX, centerZ);
        border.setSize(size);
        border.setWarningBlocks(0);
        border.setWarningTime(0);
        border.setDamagePerBlock(0);
    }

    public String name() {
        return name;
    }

    public ServerLevel level() {
        return level;
    }

    public Vec3 center() {
        return new Vec3(centerX, 0, centerZ);
    }

    public double half() {
        return half;
    }

    /** The border members see; for a storm it shrinks, for everything else it stays on the box's edges. */
    public WorldBorder border() {
        return border;
    }

    // --- settings ---

    /** Falling below this calls {@link #onEscape} (default: far below the world). */
    public Zone minY(int y) {
        this.minY = y;
        return this;
    }

    /** No placing blocks at or above this height (a ceiling against pillaring over the wall). */
    public Zone buildMaxY(int y) {
        this.buildMaxY = y;
        return this;
    }

    /** Blocks below this height can't be broken or blown up (an arena's floor base, so nobody falls into the void). */
    public Zone protectedBelowY(int y) {
        this.protectedBelowY = y;
        return this;
    }

    /**
     * A storm zone (Rift Royale): the border shrinks and hurts whoever is outside it (the mode deals that damage), but
     * nobody is stopped at it; only the hard box, which stays at the starting size, can't be left.
     */
    public Zone storm(boolean storm) {
        this.storm = storm;
        return this;
    }

    public boolean isStorm() {
        return storm;
    }

    /** What happens to a member who fell below {@link #minY}; by default they're put back where they last stood. */
    public Zone onEscape(@Nullable Consumer<ServerPlayer> onEscape) {
        this.onEscape = onEscape;
        return this;
    }

    @Nullable Consumer<ServerPlayer> escapeHandler() {
        return onEscape;
    }

    int minY() {
        return minY;
    }

    /** Shrinks (or grows) the border over {@code ticks} ticks, and tells every member. */
    public void lerpTo(double size, long ticks) {
        border.lerpSizeBetween(border.getSize(), size, ticks, level.getGameTime());
        Zones.resend(this);
    }

    /** Whether the border is still shrinking or growing. */
    public boolean moving() {
        return border.getStatus() != net.minecraft.world.level.border.BorderStatus.STATIONARY;
    }

    /** Half the border's current side length (smaller than {@link #half} once a storm has shrunk). */
    public double borderHalf() {
        return border.getSize() / 2;
    }

    // --- rules ---

    /** Whether a point is inside the hard box (with {@code inset} blocks to spare). */
    public boolean contains(double x, double z, double inset) {
        return Math.abs(x - centerX) <= half - inset && Math.abs(z - centerZ) <= half - inset;
    }

    public boolean contains(Vec3 pos) {
        return contains(pos.x, pos.z, 0);
    }

    /**
     * Whether a point is inside the wall players actually bump into, with {@code inset} to spare. Vanilla rounds a
     * border's collision box out to whole blocks, so with a centre or size off the block grid the wall stands up to
     * half a block outside the hard box; someone pressed against it is not escaping.
     */
    public boolean insideWall(double x, double z, double inset) {
        return x >= Math.floor(centerX - half) + inset && x <= Math.ceil(centerX + half) - inset
            && z >= Math.floor(centerZ - half) + inset && z <= Math.ceil(centerZ + half) - inset;
    }

    /** Whether a point is inside the border as it is now (smaller than the hard box while a storm shrinks it). */
    public boolean insideBorder(double x, double z, double inset) {
        double h = Math.min(half, borderHalf()) - inset;
        return Math.abs(x - border.getCenterX()) <= h && Math.abs(z - border.getCenterZ()) <= h;
    }

    /** Whether a block is fully inside the hard box. */
    public boolean containsBlock(BlockPos pos) {
        return pos.getX() >= centerX - half && pos.getX() + 1 <= centerX + half
            && pos.getZ() >= centerZ - half && pos.getZ() + 1 <= centerZ + half;
    }

    /** Whether members may place or break this block: inside the box, under the ceiling, above the protected base. */
    public boolean mayBuild(BlockPos pos) {
        return containsBlock(pos) && pos.getY() < buildMaxY && pos.getY() >= protectedBelowY;
    }

    /** Whether an explosion may destroy this block (same rule as building). */
    public boolean mayExplode(BlockPos pos) {
        return mayBuild(pos);
    }

    @Override
    public String toString() {
        return "Zone[" + name + " " + level.dimension().identifier() + " " + centerX + "," + centerZ + " size " + half * 2 + "]";
    }
}
