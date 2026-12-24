# Ocean Depths Spec

## Purpose

Ocean Depths is a Fabric mod for Minecraft Java `26.4.1` that brings back pre-1.7 style overworld generation: continents and archipelagos surrounded by oceans thousands of blocks wide, instead of modern generation where land is the majority and oceans read as large lakes.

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
- Islands in the open ocean are the tops of undersea landforms (mountain ranges and seamounts) that rise from a sloping sea floor, never plateaus standing on a flat floor or land that overhangs the water.
- Ocean monuments stay about as common world-wide as in vanilla. They only generate in deep ocean, which covers about 2.5× its vanilla share, so their density per area is ×0.4 rather than a plain half. Ocean ruins are 4× as dense. All other overworld structures are 2× as dense per area, to compensate for the smaller share of land.

## World generation

### Terrain (`density_function/continents/`)

- `continents` is the new continentalness. It replaces vanilla's in the noise router, so terrain shape and biome selection both follow it. It is built in three steps.
- `base = clamp(1.2 * macro + 0.25 * minecraft:overworld/continents - 0.21, -1, 1)`. `macro` is `noise/continents_macro` (base_octave -11, an 8,192-block base wavelength), which sets the continent and ocean layout. Vanilla continentalness adds coastline detail.
- `raw = base + island_uplift + open_ocean_weight * mushroom_islands` adds the open-ocean landforms:
  - `island_uplift = island_weight * ocean_islands`. `island_weight = clamp(5 * (-0.3 - base), 0, 1)` is 0 near the continents (base ≥ -0.3) and 1 in open ocean (base ≤ -0.5).
  - `ocean_islands = max(island_chains, seamounts)`.
  - `island_chains` are undersea mountain ranges. `noise/island_chains` (2,048-block wavelength), domain-warped by up to 150 blocks (`island_warp_x`, `island_warp_z`), gives long winding ridges along its zero lines: `ridge = max(0, 1 - (4 * n)^2)^2`. Each ridge lifts continentalness from `base` toward a crest level: `island_chains = max(0, ridge * (crest - base))`, with `crest = -0.19 + 0.7 * (clamp(2.5 * (extent + 0.05), 0, 1) * clamp(0.8 + 1.2 * peaks, 0, 1.4) - 0.6)`. `extent` (`noise/island_chain_extent`, 4,096 blocks) switches whole stretches of range on and off, and `peaks` (`noise/island_peaks`, 512 blocks) varies the crest along them. Crests above about -0.19 break the surface, so a range shows as a chain of islands joined by submerged ridges.
  - `seamounts = max(0, 2.5 * (noise - 0.35))^2 * (0.15 - base)` (`noise/seamounts`, 1,024 blocks) are isolated peaks. Most stay below the surface; the tallest become single islands.
  - `mushroom_islands = -1.5 * max(0, noise - 0.48)` (`noise/mushroom_islands`, 1,024 blocks), weighted by `open_ocean_weight = clamp(-5 * (base + 0.55), 0, 1)`, pushes small areas of open ocean below -1.05, where vanilla places mushroom fields, at about the vanilla rate. They keep vanilla's steep-sided plateau shape.
- `continents = spline(raw)` is a monotone remap. It leaves values below -1.0 (mushroom fields) unchanged, pushes the rest of the ocean slightly lower and land slightly higher, and is about 2.2× steeper at the coast (raw -0.27 to -0.13 maps to -0.33 to -0.02), with -0.19 as a fixed point. Coasts and island shores therefore rise quickly from the sea floor instead of leaving wide flat shallows.
- `erosion = clamp(minecraft:overworld/erosion - 0.6 * clamp(6 * island_uplift, 0, 1) * clamp(4 * (continents + 0.16), 0, 1), -1, 1)`. Low erosion is vanilla's mountainous setting, so the parts of islands above sea level rise into hills and peaks rather than flat plateaus. Where `island_uplift` is 0, which includes all of the continents, it equals vanilla erosion. The noise router (including biome selection), `offset`, `factor` and `jaggedness` read it.
- `offset`, `factor`, `jaggedness`, `depth`, `sloped_cheese`, `final_density`, `chunk_surface_level` and `preliminary_surface_level` are the vanilla 26.4 overworld functions, rewired to read `oceandepths:continents/continents` and `oceandepths:continents/erosion`. `offset` also differs from vanilla in two ways:
  - Its ocean section climbs steadily from the deepest floor (continentalness -1.0) to the coast (-0.18), instead of vanilla's two flat terraces (deep floor from -1.02 to -0.51, shelf from -0.44 to -0.18). Islands and coasts stand on sloping sea beds, as the tops of undersea mountains.
  - It adds `sea_floor_relief` (seamounts and trenches, ±~15 blocks) faded in over the deep ocean by `deep_ocean_weight`.
- `noise_settings/continents.json` is the vanilla overworld noise settings with every `minecraft:overworld/...` reference to a rewired function (noise router, `aquifers`, `spawn_target` and `debug_functions`) pointed at the copies above. The material rule, caves, aquifers and ore veins are vanilla.

### Biomes (`ContinentsBiomeSource`)

- Multi-noise preset `oceandepths:continents`. It uses the vanilla overworld parameter list with only the ocean temperature bands changed:
  - Frozen ocean: T < -0.56 (vanilla -0.45).
  - Cold ocean: -0.56 to -0.315 (vanilla -0.45 to -0.15).
  - Temperate ocean takes the freed range.
- The thresholds are temperature-noise quantiles chosen so that cold and frozen oceans keep their vanilla world share while total ocean grows from ~30% to ~50% (measured: cold and frozen 9.6% versus vanilla 9.9%). If the ocean fraction is retuned, these must be re-derived.

### Structures (`ContinentsStructures`, `ChunkGeneratorMixin`)

- When a Continents overworld creates its structure state, random-spread placements are replaced with rescaled copies. The global structure set registry is left alone.
  - Grid placements: spacing and separation are divided by sqrt(multiplier). Frequency-based placements (spacing 1) have their frequency multiplied instead.
  - Multipliers: ocean monuments ×0.4, ocean ruins ×4, the mod's own sets ×1, everything else ×2. Concentric-ring placement (strongholds) is unchanged.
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

- `/oceandepths map [block_radius] [blocks_per_pixel]` renders a biome map PNG from the generator noise (no chunk generation) to `<world>/oceandepths/` and prints the ocean percentages and how far ocean is from land (beaches and rivers count as land), on average and at most.
- `/oceandepths relief [block_radius] [blocks_per_pixel]` renders a shaded height map (sea-floor depth and land elevation) from the generator noise and prints the land share, the share of land within 3 blocks of sea level, the mean water depth and the highest point.
- `/oceandepths section [half_length] [blocks_per_pixel] [north_south]` renders a vertical cross-section through the player from the generator noise (stone, water, lava, air) and counts undercut columns, where stone sits above air or water.
- `/oceandepths sample <density_function> [block_radius] [step]` prints the mean, minimum, percentiles and maximum of a registered density function over a grid at sea level, for tuning the data files.
- `/oceandepths structures <structure> [block_radius]` counts the structures that would generate in a square, from the world's own (rescaled) placement grid and the same biome and terrain checks `/locate` uses, without generating chunks. For a structure set with several structures it repeats `StructureSet.tryGenerateStartInChunk`'s weighted pick (seeded per chunk; a pick that cannot generate is dropped and the next is drawn), so structures with overlapping biomes, such as the two city types, are each counted only where they win.
- `/oceandepths stats [chunk_radius]` generates a square of chunks and reports the water-surface share and the ocean biome breakdown. It loads chunks a batch at a time across server ticks, so large radii do not stall the server thread; `/oceandepths stats stop` cancels.
- `/scan [radius]` generates chunks and streams them to the client for map mods. When it is done with a chunk it tells the client to forget it, except for chunks in the player's normal view, which vanilla would not send again.
- `stats` and `/scan` load chunks with the mod's own `oceandepths:command_load` ticket, which is never saved and does not simulate chunks, so they never interfere with `/forceload`.

## Acceptance criteria

- A new Continents world shows oceans thousands of blocks wide around continents. Measured over 6 seeds (1, 2, 3, 42, 12345, 987654321), 65,536 × 65,536 blocks each at 32-block resolution: ocean biomes 50.0% versus vanilla 29.8%; ocean is on average 554 blocks from land (vanilla 153) and at most 2,400 to 3,500 (vanilla 820 to 1,310). Beaches and rivers count as land.
- Non-cold ocean share ≈ 2× vanilla (40.5% vs 19.8%). Cold and frozen ocean share ≈ vanilla (9.6% vs 9.9%). Deep ocean 23.6% (vanilla 9.6%). Mushroom fields 0.14% (vanilla 0.14%).
- Ocean monuments ≈ vanilla's world-wide count (0.97× over the same 6 seeds, 0.78× to 1.18× per seed).
- Islands in open ocean stand on undersea ridges or seamounts, with no undercut land (`/oceandepths section` reports 0 undercut columns).
- Expanded ocean regions are water, not dry land with ocean biomes.
- A new Default world is identical to vanilla.
- Players spawn on land.
- The project compiles cleanly and its unit and in-game tests pass with `./gradlew build`.

## Notes

- The repository's license is MIT, and the mod metadata should match.
- The derived terrain files (`offset`, `factor`, `jaggedness`, `depth`, `sloped_cheese`, `final_density`, `chunk_surface_level`, `preliminary_surface_level`, `noise_settings/continents.json`) were generated from vanilla 26.4 data by replacing the `minecraft:overworld/...` references to functions that depend on continentalness. The mod's noise files use the 26.4 format; `base_amplitude` is the value `NormalNoise` would compute for the amplitude list, so it depends only on `amplitude_modifiers`, not on `base_octave`. When updating Minecraft, regenerate them from the new vanilla data the same way.
- Vanilla decoration depends on the order chunks generate in (features spill into neighbouring chunks), so two vanilla runs of the same seed differ in most chunks block for block. Check "Default is vanilla" by comparing generator inputs (structure state, the per-step feature order, the noise router), not by diffing region files.
- The city (`structure/city.json`) places vanilla plains town centres, and vanilla templates' jigsaws name vanilla pools. Its `pool_aliases` redirect `minecraft:village/plains/streets` and `minecraft:village/plains/houses` to `oceandepths:city/streets` and `oceandepths:city/houses` inside the city only; villagers, decor, trees and animals stay on vanilla pools. Without the aliases the city's own pools are never reached. Measured over 9 cities on seed 42, the aliased pools give no farms or animal pens (vanilla pools: 79), more crossroads (915 vs 679) and more houses (335 vs 305).
- Three in five cities are abandoned. The `oceandepths:cities` set holds `oceandepths:city` (weight 2) and `oceandepths:abandoned_city` (weight 3), which have the same biomes, size and placement, so the set's weighted pick decides. The abandoned city starts from `oceandepths:city/zombie/town_centers` (vanilla's zombie plains town centres) and aliases vanilla's `village/plains/zombie/streets` and `village/plains/zombie/houses` to `oceandepths:city/zombie/streets` and `oceandepths:city/zombie/houses`: the city pools with each template swapped for its zombie variant where vanilla has one, and vanilla's `minecraft:zombie_plains` processor on houses and town centres (doors and torches removed, mossy cobblestone, cobwebs in walls and half the glass panes). Zombie villagers come from vanilla's zombie villager pool. It has no iron golem spawn override. On seed 42, `/oceandepths structures` counts 55 abandoned and 30 inhabited cities in 32,768 × 32,768 blocks (65% abandoned); a generated abandoned city held 27 zombie villagers and no villagers or golems, and its pieces were 179 zombie streets, 42 houses and no farms.
- Keep this spec in sync with the implementation when worldgen changes.
