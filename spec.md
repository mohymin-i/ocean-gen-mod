# Ocean Depths Spec

## Purpose

Ocean Depths is a Fabric mod for Minecraft Java `26.4` that brings back pre-1.7 style overworld generation: continents and archipelagos surrounded by oceans thousands of blocks wide, instead of modern generation where land is the majority and oceans read as large lakes.

It does this by replacing the terrain and biome generation for one world type, the way world-generation mods such as TerraForged or Biomes O' Plenty do. It does not just add structures or floating islands on top of vanilla terrain.

## Opt-in world type

- The mod adds the world type **Continents** (`oceandepths:continents`), listed under World Type on the Create New World screen. On a dedicated server it is selected with `level-type=oceandepths:continents`.
- Only worlds created with this world type get the changes below. Default, Large Biomes, Amplified and the other vanilla world types must generate exactly as in vanilla.
- The mod must not override vanilla worldgen data files (`data/minecraft/worldgen/...`) or mixin into vanilla generation in a way that affects other world types. Everything is keyed off the Continents noise settings.

## Goals (Continents world type)

- Non-cold ocean biomes (ocean, deep ocean, lukewarm, deep lukewarm, warm) cover about twice their vanilla share of the surface.
- Cold and frozen ocean biomes keep about their vanilla share of the surface.
- Oceans are contiguous and thousands of blocks across. Continents are thousands of blocks across, with smaller islands and archipelagos.
- Ocean biome regions are real water-covered terrain, not ocean-labelled land.
- Ocean monuments stay about as common world-wide as in vanilla. Ocean ruins are 4× as dense. All other overworld structures are 2× as dense per area, to compensate for the smaller share of land.

## World generation

### Terrain (`density_function/continents/`)

- `continents` is the new continentalness. It replaces vanilla's in the noise router, so terrain shape and biome selection both follow it:
  - `base = clamp(1.2 * macro + 0.25 * minecraft:overworld/continents - 0.20, -1, 1)`.
  - `macro` is `noise/continents_macro` (base_octave -11, an 8,192-block base wavelength), which sets the continent and ocean layout. Vanilla continentalness adds coastline detail.
  - In open ocean (base below about -0.55) `ocean_islands` raises small areas above sea level, giving real islands with normal biomes, and `mushroom_islands` lowers small areas below -1.05, giving mushroom-field islands at about the vanilla rate.
- `offset`, `factor`, `jaggedness`, `depth`, `sloped_cheese`, `final_density`, `chunk_surface_level` and `preliminary_surface_level` are the vanilla 26.4 overworld functions, rewired to read `oceandepths:continents/continents`. `offset` also adds `sea_floor_relief` (seamounts and trenches, ±~15 blocks) faded in over the deep ocean by `deep_ocean_weight`.
- `noise_settings/continents.json` is the vanilla overworld noise settings with every `minecraft:overworld/...` reference to a rewired function (noise router, `aquifers`, `spawn_target` and `debug_functions`) pointed at the copies above. The material rule, caves, aquifers and ore veins are vanilla.

### Biomes (`ContinentsBiomeSource`)

- Multi-noise preset `oceandepths:continents`. It uses the vanilla overworld parameter list with only the ocean temperature bands changed:
  - Frozen ocean: T < -0.56 (vanilla -0.45).
  - Cold ocean: -0.56 to -0.315 (vanilla -0.45 to -0.15).
  - Temperate ocean takes the freed range.
- The thresholds are temperature-noise quantiles chosen so that cold and frozen oceans keep their vanilla world share while total ocean grows from ~30% to ~49%. If the ocean fraction is retuned, these must be re-derived.

### Structures (`ContinentsStructures`, `ChunkGeneratorMixin`)

- When a Continents overworld creates its structure state, random-spread placements are replaced with rescaled copies. The global structure set registry is left alone.
  - Grid placements: spacing and separation are divided by sqrt(multiplier). Frequency-based placements (spacing 1) have their frequency multiplied instead.
  - Multipliers: ocean monuments ×0.5, ocean ruins ×4, the mod's own sets ×1, everything else ×2. Concentric-ring placement (strongholds) is unchanged.
  - Exclusion zones (pillager outposts away from villages) are rewired to the rescaled copy of the other set, and their chunk count is divided by sqrt of the other set's multiplier (outposts: 10 → 7 chunks). With the unscaled 10-chunk zone the denser village grid would reject about two thirds of outposts instead of vanilla's ~37%, leaving outposts at about 1.05× vanilla density instead of 2×.
- Other world types drop the mod's own structure sets (`oceandepths:cities`), so they stay vanilla.
- Map and `/locate` searches (`ChunkGenerator.findNearestMapStructure`) in Continents worlds reach at least 200 chunks for the wanted structure with the finest random-spread spacing. The vanilla radius counts placement grid cells, so this only widens searches for per-chunk sets (buried treasure, mineshafts): treasure maps (vanilla 50 chunks) and `/locate` (100). Measured on seed 42: the nearest buried treasure is beyond 50 chunks for about a quarter of shipwrecks, and within 3,200 blocks for all of them. Other world types keep vanilla's radius.

### Spawn (`SpawnSearch`, `NoiseBasedChunkGeneratorMixin`)

- In Continents worlds, if vanilla's 2,048-block spawn search (`NoiseSpawnFinder`, called from `NoiseBasedChunkGenerator.getOrigin`) finds no land spawn, search outward in 256-block rings up to 16,384 blocks for the nearest point that matches the noise settings' `spawn_target`. The result is both the initial spawn and the dimension origin used by structure placement. Other world types keep vanilla's result.

### Ocean decoration

- Denser kelp (temperate and lukewarm), coral (warm) and icebergs (frozen), placing vanilla's `kelp`, `warm_ocean_vegetation` and `iceberg_packed` features more often (`placed_feature/dense_kelp`, `dense_coral`, `dense_icebergs`).
- `ContinentsDecoration` adds them on server start to Continents generators only: the generator gets its own biome generation settings getter (vanilla's lists plus the additions) and its own feature order built from it. The biome registry is not modified.
- Features must not be added to the shared biome lists (for example with Fabric's `BiomeModifications`). A feature's decoration seed is its index in the generator's per-step feature order, so adding these three to the ocean biomes moves 7 vanilla features to a new index and reseeds them in every world type, Default included.
- Each placed feature still starts with the `oceandepths:continents_only` placement filter, as a safeguard if it ever reaches a non-Continents generator.

## Commands

- `/oceandepths map [block_radius] [blocks_per_pixel]` renders a biome map PNG from the generator noise (no chunk generation) to `<world>/oceandepths/` and prints the ocean percentages.
- `/oceandepths stats [chunk_radius]` generates a square of chunks and reports the water-surface share and the ocean biome breakdown. It loads chunks a batch at a time across server ticks, so large radii do not stall the server thread; `/oceandepths stats stop` cancels.
- `/scan [radius]` generates chunks and streams them to the client for map mods.
- Both load chunks with the mod's own `oceandepths:command_load` ticket, which is never saved and does not simulate chunks, so they never interfere with `/forceload`.

## Acceptance criteria

- A new Continents world shows oceans thousands of blocks wide around continents. Measured over 6 seeds: ocean biomes ~49% versus vanilla ~30%, average distance from water to land ~1,100 blocks versus ~270.
- Non-cold ocean share ≈ 2× vanilla. Cold and frozen ocean share ≈ vanilla.
- Expanded ocean regions are water, not dry land with ocean biomes.
- A new Default world is identical to vanilla.
- Players spawn on land.
- The project compiles cleanly with `./gradlew build`.

## Notes

- The repository's license is CC0-1.0, and the mod metadata should match.
- The derived terrain files (`offset`, `factor`, `jaggedness`, `depth`, `sloped_cheese`, `final_density`, `chunk_surface_level`, `preliminary_surface_level`, `noise_settings/continents.json`) were generated from vanilla 26.4 data by replacing the `minecraft:overworld/...` references to functions that depend on continentalness. The mod's noise files use the 26.4 format; `base_amplitude` is the value `NormalNoise` would compute for the amplitude list, so it depends only on `amplitude_modifiers`, not on `base_octave`. When updating Minecraft, regenerate them from the new vanilla data the same way.
- Vanilla decoration depends on the order chunks generate in (features spill into neighbouring chunks), so two vanilla runs of the same seed differ in most chunks block for block. Check "Default is vanilla" by comparing generator inputs (structure state, the per-step feature order, the noise router), not by diffing region files.
- The city (`structure/city.json`) places vanilla plains town centres, and vanilla templates' jigsaws name vanilla pools. Its `pool_aliases` redirect `minecraft:village/plains/streets` and `minecraft:village/plains/houses` to `oceandepths:city/streets` and `oceandepths:city/houses` inside the city only; villagers, decor, trees and animals stay on vanilla pools. Without the aliases the city's own pools are never reached. Measured over 9 cities on seed 42, the aliased pools give no farms or animal pens (vanilla pools: 79), more crossroads (915 vs 679) and more houses (335 vs 305).
- Keep this spec in sync with the implementation when worldgen changes.
