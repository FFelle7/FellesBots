# From biome sketches to the Rift Colosseum

[Overview](../README.md) · [Generator setup](../tools/cornucopia/README.md) · [Validation data](data/arenas.json)

These are offline renders. The [Python renderer](../tools/cornucopia/render.py) reads block models and textures from a local client jar. The overhead view shows the route through a structure. At eye level, you can check what a player actually sees on approach.

## The current centre

![Rift Colosseum views](media/colosseum.png)

The stands climb one block per row. Twelve aisles lead to the podium. The [generator](../tools/cornucopia/designs/colosseum.py) puts some chests on the upper walkway and others inside the corridor. A player can take the outside route and still find loot.

The structure ships as [colosseum.nbt](../src/main/resources/data/carpetf/structure/cornucopia/colosseum.nbt). The server [builds it incrementally](../src/main/java/carpetf/bot/RoyaleArena.java). The smaller structures below are points of interest for [Royale maps](../src/main/java/carpetf/bot/RoyaleMap.java).

| Watchtower | Rift shrine | Raider camp |
|---|---|---|
| ![Watchtower](media/poi_tower.png) | ![Shrine](media/poi_shrine.png) | ![Camp](media/poi_camp.png) |
| 1,048 blocks · 2 chests | 737 blocks · 3 chests | 761 blocks · 3 chests |

## One layout, five palettes

![All five alternative centres from above and from the south approach](media/gallery.png)

[Peaks](../tools/cornucopia/peaks.py) builds six lanes through arches, a crossing hall with six chests and bridges between the outer peaks. The dimensions vary with the crowns. The centres below share a floor plan.

| Frost Peaks | Verdant Crags |
|---|---|
| ![Snow and stone](media/cold.png) | ![Grass and rock](media/temperate.png) |

To force a design on the server, use the JVM property `-Dcarpetf.cornucopia=cold`. Other keys are `temperate`, `desert`, `nether` and `end`. The [fallback selector](../src/main/java/carpetf/bot/Cornucopia.java) samples the centre and three rings of eight biomes. A sample closer to the middle gets more votes.

## Early studies

| Sakura Vale | Dune Sea | Lost Spires |
|---|---|---|
| ![Conch pagoda](media/sakura_vale.png) | ![Caravanserai](media/dune_sea.png) | ![Serpent pyramid](media/lost_spires.png) |

These designs had individual silhouettes and floor plans. The [older generators](../tools/cornucopia/designs_old/) remain as design references. Their outputs are outside the current mod jar.

## Checking the export

Run `python tools/cornucopia/verify.py` with NumPy installed. It builds each design in a temporary directory, compares decompressed NBT bytes and checks the walkable space. Comparing the decompressed bytes keeps the gzip timestamp out of the result.

All nine exports matched. The checker found zero traps and zero unreachable chests. The [walkability model](../tools/cornucopia/kit.py) tests steps, clearance and return paths to the rim. It does not simulate crowding or whether a bot chooses the shortest path during a fight.
