package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Holder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Temporary Rift Royale harvest clearing and team spawn boxes. */
final class RoyaleArena {
    static final int PLAZA_RADIUS = 60;
    static final String COLOSSEUM = "colosseum";
    /** The ground is levelled out to here, blending back into the terrain over the last few blocks. */
    static final int FLAT_RADIUS = 100;
    private static final int BLEND = 14;
    private static final int CLEAR_HEIGHT = 30;
    private static final int MAX_FOUNDATION = 24;
    /** How far from the host the flat-ground search looks, and its grid step. */
    private static final int SEARCH_RADIUS = 1536;
    private static final int SEARCH_STEP = 96;
    /** Riftlands biomes that are gentle (preferred) or rough (avoided) ground. */
    private static final List<String> FLAT_BIOMES = List.of("wildflower_downs", "goldgrass", "oak_park", "dune_sea",
        "alpine_pasture", "duel_meadows", "meadow", "plains");
    private static final List<String> ROUGH_BIOMES = List.of("silver_peaks", "sunlit_escarpment", "painted_canyon",
        "shelf_sea", "white_coast", "frost_vale", "peaks", "ocean", "river");

    /** One team's spawn box: where its members stand, and its walls and roof (opened at the start). */
    record Box(Vec3 spawn, float yaw, List<BlockPos> walls) {
    }

    /** Design blocks arrive with their connections already worked out: no shape cascades, and nothing ever drops. */
    private static final int PLACE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private final ServerLevel level;
    private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
    /** The biome's cornucopia, or null when the original harvest horn was built instead. */
    private Cornucopia.@org.jspecify.annotations.Nullable Design design;
    final List<BlockPos> centreChests = new ArrayList<>();
    final List<BlockPos> outerChests = new ArrayList<>();
    final List<Box> boxes = new ArrayList<>();
    final BlockPos centre;

    /** A map-mode arena stands in a fresh area that is never used again: nothing is recorded for a restore. */
    private boolean disposable;

    RoyaleArena(ServerLevel level, BlockPos site) {
        this.level = level;
        this.centre = site;
    }

    void disposable() {
        disposable = true;
    }

    boolean isDisposable() {
        return disposable;
    }

    // --- finding flat ground ---

    /**
     * The flattest dry stretch near {@code near}, judged from the world generator's own terrain heights (so nothing
     * has to be generated to look), with a bonus for Riftlands' gentle biomes and a small one for being close.
     */
    static BlockPos findFlatSite(ServerLevel level, BlockPos near) {
        return findFlatSite(level, near, SEARCH_RADIUS);
    }

    static BlockPos findFlatSite(ServerLevel level, BlockPos near, int searchRadius) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState noise = level.getChunkSource().randomState();
        int sea = level.getSeaLevel();
        BlockPos best = near;
        double bestScore = Double.MAX_VALUE;
        for (int gx = -searchRadius; gx <= searchRadius; gx += SEARCH_STEP) {
            for (int gz = -searchRadius; gz <= searchRadius; gz += SEARCH_STEP) {
                int x = near.getX() + gx;
                int z = near.getZ() + gz;
                double score = roughness(generator, noise, level, x, z, sea, 2, 26);
                if (score >= bestScore) {
                    continue;
                }
                score += biomeScore(level, x, height(generator, noise, level, x, z), z) + Math.sqrt(gx * gx + gz * gz) / 300;
                if (score < bestScore) {
                    bestScore = score;
                    best = new BlockPos(x, 0, z);
                }
            }
        }
        // A closer look around the best spot.
        BlockPos coarse = best;
        bestScore = Double.MAX_VALUE;
        for (int dx = -SEARCH_STEP / 2; dx <= SEARCH_STEP / 2; dx += 16) {
            for (int dz = -SEARCH_STEP / 2; dz <= SEARCH_STEP / 2; dz += 16) {
                int x = coarse.getX() + dx;
                int z = coarse.getZ() + dz;
                double score = roughness(generator, noise, level, x, z, sea, 3, FLAT_RADIUS - 4);
                if (score < bestScore) {
                    bestScore = score;
                    best = new BlockPos(x, height(generator, noise, level, x, z), z);
                }
            }
        }
        return best;
    }

    /** How uneven (and how wet) the ground is on rings around a point. Lower is flatter. */
    private static double roughness(ChunkGenerator generator, RandomState noise, ServerLevel level, int x, int z, int sea,
                                    int rings, int radius) {
        List<Integer> heights = new ArrayList<>();
        heights.add(height(generator, noise, level, x, z));
        for (int ring = 1; ring <= rings; ring++) {
            int r = radius * ring / rings;
            for (int i = 0; i < 8; i++) {
                double angle = i * Math.PI / 4;
                heights.add(height(generator, noise, level, x + (int) (Math.cos(angle) * r), z + (int) (Math.sin(angle) * r)));
            }
        }
        int min = heights.stream().mapToInt(Integer::intValue).min().orElse(0);
        int max = heights.stream().mapToInt(Integer::intValue).max().orElse(0);
        double mean = heights.stream().mapToInt(Integer::intValue).average().orElse(0);
        double spread = Math.sqrt(heights.stream().mapToDouble(h -> (h - mean) * (h - mean)).average().orElse(0));
        double wet = heights.stream().filter(h -> h <= sea + 1).count() * 25.0;
        return (max - min) + spread * 2 + wet;
    }

    private static int height(ChunkGenerator generator, RandomState noise, ServerLevel level, int x, int z) {
        return generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, noise);
    }

    private static double biomeScore(ServerLevel level, int x, int y, int z) {
        Holder<Biome> biome = level.getBiome(new BlockPos(x, y, z));
        String id = biome.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
        if (FLAT_BIOMES.stream().anyMatch(id::contains)) {
            return -4;
        }
        return ROUGH_BIOMES.stream().anyMatch(id::contains) ? 12 : 0;
    }

    // --- building ---

    /**
     * Grades the clearing and builds the cornucopia for the biome the arena stands in (see {@link Cornucopia}); if no
     * design can be loaded it falls back to the original harvest horn.
     */
    void buildCentre() {
        while (!buildCentreStep(Long.MAX_VALUE)) {
            // all in one go
        }
    }

    /** Where a gradual build is: -1 not started, then the grading row (dx), then the design block index. */
    private int buildRow = Integer.MIN_VALUE;
    private int buildBlock;
    private boolean centreBuilt;

    boolean centreBuilt() {
        return centreBuilt;
    }

    /**
     * Builds the centre a piece at a time (1.1.8): grading rows of the clearing, then the design's blocks, until
     * {@code deadline} (System.nanoTime). @return true once it is all built
     */
    boolean buildCentreStep(long deadline) {
        if (centreBuilt) return true;
        if (buildRow == Integer.MIN_VALUE) {
            // Since 1.1.8 every Royale gets the Rift Colosseum (the user's pick); -Dcarpetf.cornucopia still forces a design.
            String forced = System.getProperty("carpetf.cornucopia");
            design = forced == null || forced.isBlank() ? Cornucopia.load(COLOSSEUM) : null;
            if (design == null) design = Cornucopia.forSite(level, centre);
            if (design == null) {
                buildHarvestCentre();
                centreBuilt = true;
                return true;
            }
            carpetf.CarpetF.LOGGER.info("Rift Royale centre: {} at {}", design.title(), centre.toShortString());
            buildRow = -FLAT_RADIUS;
            buildBlock = 0;
        }
        int y0 = centre.getY();
        int cx = centre.getX();
        int cz = centre.getZ();
        int clearTo = Math.max(CLEAR_HEIGHT, design.maxY() + 2);
        while (buildRow <= FLAT_RADIUS) {
            int dx = buildRow++;
            for (int dz = -FLAT_RADIUS; dz <= FLAT_RADIUS; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > FLAT_RADIUS + 0.5) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                if (d <= PLAZA_RADIUS + 0.5) {
                    // The design brings its own floor at y0 (and any pools below it).
                    foundation(x, z, y0 - 1, design.fill());
                    clearAbove(x, z, y0, clearTo);
                } else {
                    int natural = ground(x, z) - 1;
                    double t = Mth.clamp((d - (FLAT_RADIUS - BLEND)) / BLEND, 0, 1);
                    fieldColumn(x, z, (int) Math.round(Mth.lerp(t, y0 - 1, natural)), design.field(), design.fill());
                }
            }
            if (System.nanoTime() > deadline) return false;
        }
        List<Cornucopia.Placed> blocks = design.blocks();
        while (buildBlock < blocks.size()) {
            Cornucopia.Placed p = blocks.get(buildBlock++);
            set(centre.offset(p.x(), p.y(), p.z()), p.state(), PLACE);
            if ((buildBlock & 1023) == 0 && System.nanoTime() > deadline) return false;
        }
        design.centreChests().forEach(p -> centreChests.add(centre.offset(p)));
        design.outerChests().forEach(p -> outerChests.add(centre.offset(p)));
        centreBuilt = true;
        return true;
    }

    /**
     * A point of interest: levels a pad of {@code flat} blocks round {@code at} (blending into the ground over the
     * last {@code blend}) and places the design on it. @return its chests (in world positions)
     */
    List<BlockPos> placePoi(Cornucopia.Design poi, BlockPos at, int flat, int blend) {
        int y0 = at.getY();
        int clearTo = poi.maxY() + 2;
        int inner = flat - blend;
        for (int dx = -flat; dx <= flat; dx++) {
            for (int dz = -flat; dz <= flat; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > flat + 0.5) continue;
                int x = at.getX() + dx, z = at.getZ() + dz;
                if (d <= inner + 0.5) {
                    foundation(x, z, y0 - 1, poi.fill());
                    clearAbove(x, z, y0 - 1, clearTo);
                    set(new BlockPos(x, y0 - 1, z), poi.field());
                } else {
                    int natural = ground(x, z) - 1;
                    double t = Mth.clamp((d - inner) / blend, 0, 1);
                    fieldColumn(x, z, (int) Math.round(Mth.lerp(t, y0 - 1, natural)), poi.field(), poi.fill());
                }
            }
        }
        for (Cornucopia.Placed p : poi.blocks()) {
            set(at.offset(p.x(), p.y(), p.z()), p.state(), PLACE);
        }
        List<BlockPos> chests = new ArrayList<>();
        poi.centreChests().forEach(p -> chests.add(at.offset(p)));
        poi.outerChests().forEach(p -> chests.add(at.offset(p)));
        return chests;
    }

    /** The ground height a point of interest is built at: the middle of the ground under its pad. */
    int poiFloor(BlockPos at, int radius) {
        List<Integer> heights = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            double a = i * Math.PI / 4;
            int r = i == 8 ? 0 : radius;
            heights.add(ground(at.getX() + (int) Math.round(Math.cos(a) * r), at.getZ() + (int) Math.round(Math.sin(a) * r)));
        }
        heights.sort(Integer::compare);
        return heights.get(heights.size() / 2);
    }

    /** The design's name, for messages ("The Garland Horn - Wildflower Downs"), or the original horn's. */
    String designTitle() {
        return design == null ? "The Harvest Horn" : design.title();
    }

    /** The original harvest horn: the fallback when no biome design loads. */
    private void buildHarvestCentre() {
        int y0 = centre.getY();
        int cx = centre.getX();
        int cz = centre.getZ();
        for (int dx = -FLAT_RADIUS; dx <= FLAT_RADIUS; dx++) {
            for (int dz = -FLAT_RADIUS; dz <= FLAT_RADIUS; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > FLAT_RADIUS + 0.5) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                if (d <= PLAZA_RADIUS + 0.5) {
                    plazaColumn(x, z, y0, d);
                } else {
                    // The field: level at the plaza height, easing back to the natural ground at the edge.
                    int natural = ground(x, z) - 1;
                    double t = Mth.clamp((d - (FLAT_RADIUS - BLEND)) / BLEND, 0, 1);
                    fieldColumn(x, z, (int) Math.round(Mth.lerp(t, y0 - 1, natural)));
                }
            }
        }
        landing();
        harvestHall();
        harvestSpill();
        terraces();
        // The best loot: eight chests on the top step, facing out.
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            BlockPos pos = new BlockPos(Mth.floor(cx + 0.5 + Math.cos(angle) * 2.6), y0 + 4,
                Mth.floor(cz + 0.5 + Math.sin(angle) * 2.6));
            if (!pos.equals(centre.above(4))) {
                chest(pos, Direction.getApproximateNearest(Math.cos(angle), 0, Math.sin(angle)));
                centreChests.add(pos);
            }
        }
        for (int i = 0; i < 16; i++) {
            double angle = Math.PI / 16 + i * Math.PI / 8;
            BlockPos pos = new BlockPos(Mth.floor(cx + 0.5 + Math.cos(angle) * 24), y0 + 1,
                Mth.floor(cz + 0.5 + Math.sin(angle) * 24));
            chest(pos, Direction.getApproximateNearest(Math.cos(angle), 0, Math.sin(angle)));
            outerChests.add(pos);
        }
    }

    private void plazaColumn(int x, int z, int y0, double d) {
        foundation(x, z, y0 - 1, Blocks.TUFF_BRICKS.defaultBlockState());
        clearAbove(x, z, y0);
        int dx = x - centre.getX(), dz = z - centre.getZ();
        double angle = Math.atan2(dz, dx);
        double lane=d*Math.abs(Math.sin(4*angle))/4;
        double court=Math.abs(d-24);
        double wear=Math.sin(dx*.49+dz*.13)+Math.cos(dz*.37-dx*.21);
        Block floor;
        if (d<15 || lane<2.2 || court<1.6) {
            boolean joint=Math.floorMod(dx+dz,7)==0 && Math.floorMod(dx-dz,5)<3;
            floor=joint?Blocks.TUFF_BRICKS:wear>.72?Blocks.POLISHED_ANDESITE:Blocks.STONE_BRICKS;
        } else if ((lane<3.2 && d<39) || court<2.5) {
            floor=Blocks.CUT_SANDSTONE;
        } else {
            // Eight ears of grain inlaid between the approach paths.
            double stem=d*Math.sin(8*(angle-Math.PI/8))/8;
            double grain=(d-16)%4;
            boolean stalk=d>15 && d<23 && lane>3 && (Math.abs(stem)<.55 ||
                Math.abs(Math.abs(stem)-grain*.68)<.57);
            floor=stalk?Blocks.DYED_TERRACOTTA.yellow():wear>1.15?Blocks.MOSS_BLOCK:Blocks.GRASS_BLOCK;
        }
        set(new BlockPos(x, y0, z), floor.defaultBlockState());
    }

    private void fieldColumn(int x, int z, int surface) {
        fieldColumn(x, z, surface, Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.DIRT.defaultBlockState());
    }

    private void fieldColumn(int x, int z, int surface, BlockState top, BlockState fill) {
        foundation(x, z, surface - 1, fill);
        clearAbove(x, z, surface);
        set(new BlockPos(x, surface, z), top);
    }

    /** Fills from {@code top} down until it meets solid ground. */
    private void foundation(int x, int z, int top, BlockState fill) {
        for (int y = top; y >= top - MAX_FOUNDATION; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (BotWorld.blocksMovement(level, pos) && level.getFluidState(pos).isEmpty()) {
                break;
            }
            set(pos, fill);
        }
    }

    private void clearAbove(int x, int z, int surface) {
        clearAbove(x, z, surface, CLEAR_HEIGHT);
    }

    private void clearAbove(int x, int z, int surface, int height) {
        int top = Math.max(surface + height, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
        // Top-down, so restore() (which runs in reverse) puts the ground back before the plants that stand on it.
        for (int y = top; y >= surface + 1; y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!level.getBlockState(pos).isAir()) {
                set(pos, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private void place(int x, int y, int z, Block block) {
        set(centre.offset(x, y, z), block.defaultBlockState());
    }

    // A chamfered processional deck with four inset stairways and a gilded compass floor.
    private void landing() {
        for(int y=1;y<=3;y++){
            int width=17-y, depth=14-y;
            for(int x=-width;x<=width;x++) for(int z=-depth;z<=depth;z++){
                int ax=Math.abs(x), az=Math.abs(z);
                int bevel=width+depth-5-ax-az;
                if(bevel<0)continue;
                boolean rim=ax==width || az==depth || bevel==0;
                if((ax==width && az<=3) || (az==depth && ax<=3)){
                    Direction inward=ax==width?(x>0?Direction.WEST:Direction.EAST)
                        :(z>0?Direction.NORTH:Direction.SOUTH);
                    set(centre.offset(x,y,z),Blocks.SMOOTH_SANDSTONE_STAIRS.defaultBlockState()
                        .setValue(StairBlock.FACING,inward));
                } else {
                    boolean inlay=y==3 && (ax+az==8 || (ax==az && ax<=5));
                    place(x,y,z,inlay?Blocks.DYED_TERRACOTTA.yellow():rim?(y==2?Blocks.CHISELED_TUFF_BRICKS:Blocks.CUT_SANDSTONE)
                        :y==3?Blocks.SMOOTH_SANDSTONE:Blocks.TUFF_BRICKS);
                }
            }
        }
    }

    private void harvestHall(){
        // The stone trestles sit under the heavy return of the horn; the arched aisle remains clear.
        for(int x:new int[]{-19,-13}){
            int mid=x==-19?-4:-2;
            for(int dz=-2;dz<=2;dz++){
                int top=x==-19?10:8;
                for(int y=1;y<=top;y++){
                    if(Math.abs(dz)<2 && y>2 && y<top-1)continue;
                    place(x,y,mid+dz,y==1 || y==top?Blocks.CHISELED_TUFF_BRICKS:
                        y>=top-1?Blocks.CUT_SANDSTONE:Blocks.TUFF_BRICKS);
                }
            }
        }
        // Resolve overlaps where individual woven strips meet before sending block updates.
        Map<BlockPos,HarvestHorn.Finish> shell=new LinkedHashMap<>();
        HarvestHorn.build((x,y,z,finish)->shell.put(centre.offset(x,y,z),finish));
        shell.forEach((pos,finish)->set(pos,(switch(finish){
            case WALNUT -> Blocks.DARK_OAK_PLANKS;
            case AMBER -> Blocks.STRIPPED_SPRUCE_WOOD;
            case REED -> Blocks.BAMBOO_MOSAIC;
            case LIGHT_REED -> Blocks.STRIPPED_OAK_WOOD;
            case COPPER -> Blocks.CUT_COPPER.waxed().unaffected();
            case VERDIGRIS -> Blocks.CUT_COPPER.waxed().weathered();
            case GOLD -> Blocks.RAW_GOLD_BLOCK;
        }).defaultBlockState()));
        // Four lantern standards mark the stair landings. Each has a stone foot and a lit cage.
        for(int x:new int[]{-10,10}) for(int z:new int[]{-9,9}){
            place(x,4,z,Blocks.CHISELED_TUFF_BRICKS);
            place(x,5,z,Blocks.TUFF_BRICK_WALL);
            place(x,6,z,Blocks.CHISELED_SANDSTONE);
            place(x,7,z,Blocks.OCHRE_FROGLIGHT);
            place(x,8,z,Blocks.CUT_SANDSTONE_SLAB);
        }
    }

    private int deckTop(int x,int z){
        for(int y=3;y>=1;y--){
            int ax=Math.abs(x),az=Math.abs(z),width=17-y,depth=14-y;
            if(ax<=width && az<=depth && ax+az<=width+depth-5)return y;
        }
        return 0;
    }

    private void harvestSpill(){
        // A pair of low drifts spills out of the bell, parting around the east stair.
        for(int side:new int[]{-1,1}){
            int end=side>0?19:15;
            for(int x=7;x<=end;x++){
                double t=(x-7.)/(end-7);
                int mid=side*(int)Math.round(5+2*Math.sin(t*Math.PI)+t);
                int width=(int)Math.round(2.35*(1-t));
                for(int dz=-width;dz<=width;dz++){
                    int z=mid+dz,base=deckTop(x,z);
                    int layer=1+(x<12 && Math.abs(dz)<width?1:0)+(x==9 && dz==0?1:0);
                    for(int y=1;y<=layer;y++){
                        int pattern=Math.floorMod(x+z*2+y,9);
                        if(pattern<3){
                            var axis=(x+dz)%2==0?Direction.Axis.X:Direction.Axis.Z;
                            set(centre.offset(x,base+y,z),Blocks.HAY_BLOCK.defaultBlockState()
                                .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,axis));
                        } else {
                            place(x,base+y,z,pattern<6?Blocks.PUMPKIN:Blocks.MELON);
                        }
                    }
                }
            }
        }
    }

    // Tapered retaining beds sit between the radial approaches.
    private void terraces() {
        for (int bed = 0; bed < 8; bed++) {
            double angle = (bed + .5) * Math.PI / 4;
            double cos = Math.cos(angle), sin = Math.sin(angle);
            double radius = 31 + 3 * Math.sin(2.1 * bed);
            int half = 5 + bed % 3;
            for (int x = -40; x <= 40; x++) {
                for (int z = -40; z <= 40; z++) {
                    double along = -x * sin + z * cos;
                    if (Math.abs(along) > half) continue;
                    double depth = x * cos + z * sin - radius + .065 * along * along;
                    if (depth < 0 || depth >= 3.6) continue;
                    if (depth < 1.15) {
                        place(x, 1, z, Blocks.TUFF_BRICKS);
                        place(x, 2, z, along < -half + 2 ? Blocks.MOSSY_STONE_BRICKS
                            : along < half - 2 ? Blocks.TUFF_BRICK_SLAB : Blocks.MOSS_CARPET);
                    } else {
                        place(x, 1, z, Blocks.MOSS_BLOCK);
                        if (depth > 2 && along < -1) place(x, 2, z, Blocks.AZALEA);
                        else if (depth > 2.7) place(x, 2, z, Blocks.FERN);
                    }
                }
            }
        }
    }

    /**
     * One glass box per team, in rings around the field (as many rings as it takes), each on the ground and facing
     * the middle.
     *
     * @param colours one stained glass per team (reused round-robin)
     */
    void buildBoxes(int teams, int teamSize, List<Block> colours) {
        int half = teamSize <= 2 ? 1 : 2;
        double spacing = half == 1 ? 11 : 14;
        double radius = FLAT_RADIUS + 24;
        int placed = 0;
        while (placed < teams) {
            int fits = Math.max(1, (int) (2 * Math.PI * radius / spacing));
            int here = Math.min(fits, teams - placed);
            double offset = (placed % 2 == 0 ? 0 : 0.5) * 2 * Math.PI / fits;
            for (int i = 0; i < here; i++, placed++) {
                double angle = offset + 2 * Math.PI * i / here;
                box(Mth.floor(centre.getX() + 0.5 + Math.cos(angle) * radius),
                    Mth.floor(centre.getZ() + 0.5 + Math.sin(angle) * radius), half, colours.get(placed % colours.size()));
            }
            radius += spacing + 8;
        }
    }

    private void box(int bx, int bz, int half, Block glass) {
        int by = ground(bx, bz);
        List<BlockPos> walls = new ArrayList<>();
        for (int dx = -half - 1; dx <= half + 1; dx++) {
            for (int dz = -half - 1; dz <= half + 1; dz++) {
                boolean edge = Math.abs(dx) == half + 1 || Math.abs(dz) == half + 1;
                set(new BlockPos(bx + dx, by - 1, bz + dz), Blocks.SMOOTH_STONE.defaultBlockState());
                for (int y = 0; y <= 3; y++) {
                    BlockPos pos = new BlockPos(bx + dx, by + y, bz + dz);
                    if (edge || y == 3) {
                        set(pos, glass.defaultBlockState());
                        walls.add(pos);
                    } else {
                        set(pos, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        float yaw = (float) (Mth.atan2(centre.getZ() - bz, centre.getX() - bx) * Mth.RAD_TO_DEG) - 90f;
        boxes.add(new Box(new Vec3(bx + 0.5, by, bz + 0.5), yaw, walls));
    }

    /** The boxes' walls and roofs go, all at once. */
    void openBoxes() {
        for (Box box : boxes) {
            for (BlockPos pos : box.walls()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** The furthest box from the middle. */
    double outerRadius() {
        Vec3 middle = Vec3.atBottomCenterOf(centre);
        return boxes.stream().mapToDouble(b -> b.spawn().distanceTo(middle)).max().orElse(FLAT_RADIUS);
    }

    /** Everything back the way it was. Chests are emptied first so nothing spills. */
    void restore() {
        for (BlockPos pos : original.keySet()) {
            if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
                chest.clearContent();
            }
        }
        List<BlockPos> order = new ArrayList<>(original.keySet());
        for (int i = order.size() - 1; i >= 0; i--) {
            BlockPos pos = order.get(i);
            // Put back exactly what was there: no shape cascades and no drops from half-restored neighbours.
            level.setBlock(pos, original.get(pos), PLACE);
        }
        original.clear();
    }

    // --- helpers ---

    private void chest(BlockPos pos, Direction facing) {
        set(pos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing));
    }

    private void set(BlockPos pos, BlockState state) {
        // No shape cascades: a plant whose ground is cleared must not pop before its own state has been recorded.
        set(pos, state, PLACE);
    }

    private void set(BlockPos pos, BlockState state, int flags) {
        if (disposable) {
            level.setBlock(pos, state, flags);
            return;
        }
        BlockPos key = pos.immutable();
        BlockState now = level.getBlockState(key);
        if (now == state && !original.containsKey(key)) {
            return;
        }
        original.putIfAbsent(key, now);
        level.setBlock(key, state, flags);
    }

    /** The first free block above the ground (ignoring leaves), loading the chunk if needed. */
    private int ground(int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }
}

