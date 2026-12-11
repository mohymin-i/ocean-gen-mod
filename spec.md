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
  - Exclusion zones (pillager outposts away from villages) are rewired to the rescaled copy of the other set.
- Other world types drop the mod's own structure sets (`oceandepths:cities`), so they stay vanilla.

### Spawn (`SpawnSearch`, `NoiseSpawnFinderMixin`)

- If vanilla's 2,048-block spawn search (`NoiseSpawnFinder`) finds no land spawn, search outward in 256-block rings up to 16,384 blocks for the nearest point that matches the noise settings' `spawn_target`. Vanilla world types essentially never reach this fallback.

### Ocean decoration

- Denser kelp (temperate and lukewarm), coral (warm) and icebergs (frozen), placing vanilla's `kelp`, `warm_ocean_vegetation` and `iceberg_packed` features more often. Each placed feature starts with the `oceandepths:continents_only` placement filter, because biome feature lists are shared across world types.

## Commands

- `/oceandepths map [block_radius] [blocks_per_pixel]` renders a biome map PNG from the generator noise (no chunk generation) to `<world>/oceandepths/` and prints the ocean percentages.
- `/oceandepths stats [chunk_radius]` force-generates a square of chunks and reports the water-surface share and the ocean biome breakdown.
- `/scan [radius]` generates chunks and streams them to the client for map mods.
- `/locate structure` searches up to 1,000 chunks (vanilla: 100). This is global, but it only affects command search range, not generation.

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
- Keep this spec in sync with the implementation when worldgen changes.
