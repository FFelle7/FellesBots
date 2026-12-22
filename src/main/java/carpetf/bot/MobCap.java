package carpetf.bot;

/**
 * How many mobs count against each player's own limit, for one tick of natural spawning. The game keeps a list of
 * nearby players per chunk and a map per player; with 500 bots that is about a million list entries every tick. This
 * keeps the same numbers in arrays and gives the same answers.
 */
public final class MobCap {
    /** ChunkMap.playerIsCloseEnoughForSpawning: closer than 128 blocks to the middle of the chunk. */
    private static final double NEAR_SQ = 16384.0;

    private final double[] x, z;
    private final int players;
    /** {@code counts[kind * players + player]}, so asking about one kind walks straight through memory. */
    private final int[] counts;

    /** @param x where each player stands; nobody moves while mobs spawn */
    public MobCap(double[] x, double[] z, int players, int kinds) {
        this.x = x;
        this.z = z;
        this.players = players;
        this.counts = new int[players * kinds];
    }

    public void add(int chunkX, int chunkZ, int kind) {
        double middleX = middle(chunkX), middleZ = middle(chunkZ);
        for (int i = 0, at = kind * players; i < players; i++) {
            if (near(i, middleX, middleZ)) counts[at + i]++;
        }
    }

    /** Whether any player near this chunk has room for one more mob of this kind. */
    public boolean canSpawn(int chunkX, int chunkZ, int kind, int max) {
        double middleX = middle(chunkX), middleZ = middle(chunkZ);
        for (int i = 0, at = kind * players; i < players; i++) {
            if (counts[at + i] < max && near(i, middleX, middleZ)) return true;
        }
        return false;
    }


    private boolean near(int player, double middleX, double middleZ) {
        double xd = middleX - x[player], zd = middleZ - z[player];
        return xd * xd + zd * zd < NEAR_SQ;
    }

    private static double middle(int chunk) {
        return (chunk << 4) + 8;
    }
}
