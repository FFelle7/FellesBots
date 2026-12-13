# Generating a Rift Royale plaza

The five alternative peak designs share [one generator](peaks.py) and use different palettes. Each 121 × 121 site has six approaches, six outer peaks and six chests in the crossing hall. [See the renders and validation report](../../docs/ARENAS.md).

The default Colosseum and three landmarks have separate generators. Use `python tools/cornucopia/verify.py` to validate all nine structures without writing to the resources directory.

Run from the repository root with Python 3.12. The export command overwrites the five structures under `src/main/resources/data/carpetf/structure/cornucopia/`. Use a clean checkout when comparing results.

```sh
python -m pip install numpy Pillow
python tools/cornucopia/build_all.py
python tools/cornucopia/preview.py cold
python tools/cornucopia/build_all.py --gallery
```

The first generator command writes `out/report.json`. Both rendering commands need a local Minecraft client jar. Set `MC_CLIENT_JAR` to its absolute path. `blockdata.json` (block properties and default states) comes from the vanilla data generator's
`blocks.json` report for 26.3.

## Earlier biome studies

The following catalogue describes the older 91 × 91 designs in [designs_old](designs_old/). They are retained for comparison and may depend on earlier versions of the toolkit. The current build does not export them.

| Biome | Design |
| --- | --- |
| `alpine_pasture` | The Great Alphorn: a spruce alphorn on timber trestles, bell resting on a fieldstone dais |
| `ashen_caldera` | The Crucible Horn Foundry: a blackstone foundry, a crucible horn pouring gold into a casting basin |
| `autumn_grove` | The Harvest Horn: the original woven horn, with cruck gateways, autumn poplars and harvest wagons |
| `dune_sea` | The Oasis Caravanserai: four tiled iwans, minarets, a lapis-ribbed dome over a brass horn |
| `end_rift` | The Void Horn: obsidian arches, a floating purpur-and-amethyst horn, chorus groves |
| `frost_vale` | The Tusk Lodge: a mammoth-bone lodge, tusk arches and a giant hollow tusk |
| `goldgrass` | The Kudu Granary: a thatched granary framed by two spiral kudu horns, acacias, termite mounds |
| `ice_shelf` | The Glacier Horn: a faceted ice horn on snow-capped ice risers, ice spikes, igloos |
| `lost_spires` | The Serpent Pyramid: a stepped pyramid climbed by a feathered jade serpent |
| `moorland` | The Carnyx Broch: a drystone broch with a bronze boar-headed carnyx, henge, shielings |
| `oak_park` | The Horn Oak: a hollow oak grown into a horn on an octagonal terrace, park oaks, lamps |
| `painted_canyon` | The Strata Horn Pueblo: an adobe pueblo, a striped horn from a hoodoo, mesas, ramadas |
| `pale_moor` | The Chapter House of the Pale Horn: a ruined Gothic chapter house, a gnarled pale-oak horn |
| `pine_march` | The Mead Horn Stave Hall: an octagonal stave hall and a gilded drinking horn |
| `rift_scar` | The Vent Horn Causeway: hex basalt columns, a sulfur fissure, a tuff and cinnabar vent horn |
| `sakura_vale` | The Conch Pagoda: a five-storey pagoda, a horagai conch, torii, koi ponds, tea pavilions |
| `salt_pan` | The Halite Horn: stepped salt-works, a rose-and-white cubic crystal horn |
| `shelf_sea` | The Nautilus Lagoon: a prismarine reef in a wadeable lagoon, a giant nautilus |
| `silver_peaks` | The Ram's Horn Citadel: a crenellated sanctuary crowned by two curling ram's horns |
| `stone_forest` | The Ammonite Grotto: an ammonite fossil in karst, pinnacles linked by natural arches |
| `sunlit_escarpment` | The Armillary Sundial: a gilded sundial, a golden gnomon horn, copper armillary rings |
| `white_coast` | The Foghorn Lighthouse: a Cycladic terrace, a striped lighthouse and foghorn, blue-domed chapels |
| `wildflower_downs` | The Garland Horn: a chalk barrow carrying a flowering topiary horn, maypoles, arbours |

Biomes from other presets map to the closest design by keyword (`Cornucopia.KEYWORDS`). Anything else gets
`wildflower_downs`. To force one design for testing, start the server with `-Dcarpetf.cornucopia=<biome>`. To
look at a design in game without a match, use `/place template carpetf:cornucopia/<biome> <x> <y> <z>`. The
template's corner goes at the given position, so the plaza centre lands 45 blocks in on x and z.

## Historical constraints for the 91 × 91 designs

- The plaza is the disc of radius 45 at the arena's floor height. The surrounding field (to radius 80) is levelled
  by `RoyaleArena` using the design's own field and fill blocks.
- Every design has 12 centre chests within radius 15 and 24 outer chests in the 26–37 ring. That's 36, up from the
  original 8 + 16, so 100–500 players spread over more fights.
- Eight radial lanes, at least 5 wide, run clear from radius 16 outward. Cover between them is broken up and at most
  3 high.
- `Build.walkability()` models standing heights, steps (jump ≤ 1 block), drops and headroom. Every chest must be
  reachable from the plaza rim and lootable from within 2.4 blocks (the bot loot distance). Every spot a player can
  reach or fall into must lead back to the rim, with zero traps.
- Falling blocks need support, plants need soil (any without it are pruned), and water must be fully contained.
  Leaves are made persistent and walls, fences and panes get their connections computed.

