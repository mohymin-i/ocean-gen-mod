# Ocean Depths

[![build](https://github.com/mohymin-i/ocean-gen-mod/actions/workflows/build.yml/badge.svg)](https://github.com/mohymin-i/ocean-gen-mod/actions/workflows/build.yml)

Fabric mod for Minecraft Java 26.4.1 that adds a **Continents** world type: pre-1.7 style generation, with continents and archipelagos separated by oceans thousands of blocks wide, instead of modern generation where land dominates and oceans are closer to large lakes.

The mod changes the terrain generator itself (continentalness, terrain shape and biome layout) the way world-generation mods such as TerraForged do. It does not just place structures or floating islands on top of vanilla terrain. Islands out at sea are the peaks of undersea mountain ranges and seamounts that rise from a sloping sea floor.

## Using it

- **Requires** Minecraft 26.4.1 (any 26.4.x release loads it), Fabric Loader 0.20.1 or newer, Fabric API and Java 25. Put the jar in the `mods` folder of the server, or of your game for singleplayer.
- **Singleplayer:** Create New World → More → **World Type: Continents**.
- **Dedicated server:** set `level-type=oceandepths\:continents` in `server.properties` before the world is first generated.

Default, Large Biomes, Amplified and the other vanilla world types are unchanged. Existing worlds keep their original generator.

## What Continents changes

Figures are averages over 6 seeds, each sampled every 32 blocks over 65,536 × 65,536 blocks with `/oceandepths map` and `/oceandepths structures`, compared with Default worlds on the same seeds and areas. Beaches and rivers count as land for the distances.

| | Vanilla | Continents |
|---|---|---|
| Ocean biomes (total) | 29.8% | 50.0% |
| Non-cold oceans (ocean, deep, lukewarm, warm) | 19.8% | 40.5% (2.0× vanilla) |
| Cold and frozen oceans | 9.9% | 9.6% |
| Deep ocean biomes | 9.6% | 23.6% |
| Mushroom fields | 0.14% | 0.14% |
| Average distance from ocean to land | 153 blocks | 554 blocks |
| Farthest point from land | 820 to 1,310 blocks | 2,400 to 3,500 blocks |
| Ocean monuments (world-wide count) | 100% | 97% |

- **Continent-scale terrain.** A new continentalness field combines a very low-frequency continent noise (8,192-block base wavelength) with vanilla's continentalness as coastline detail. Terrain and biomes both read it, so oceans are real water and continents have real coasts, beaches, rivers and inland mountains.
- **Islands that are real landforms.** Long undersea mountain ranges wind through the open ocean. Their highest stretches break the surface as chains of islands joined by submerged ridges, and isolated seamounts sometimes reach the surface as single islands. Island cores are hilly or mountainous, with the sea floor sloping up to them, so islands read as the tops of mountains rather than flat plates on a flat floor. They get normal climate-based biomes (beach, jungle, forest, snowy...). Rare mushroom-field islands appear in the deep ocean at about the vanilla rate, with vanilla's steep-sided plateau shape.
- **Coasts and sea floor.** The sea floor slopes steadily from the deep ocean up to the coasts, instead of vanilla's two flat terraces, and coasts rise out of the water more quickly, with fewer wide flat shallows. Deep-ocean floors also get seamounts and trenches.
- **Ocean temperatures.** Cold and frozen oceans keep roughly their vanilla share of the world. The rest of the extra ocean is temperate, lukewarm or warm.
- **Structures,** scaled per unit area in Continents worlds only:
  - Ocean monuments: 0.4× the density per area. Monuments need deep ocean, and Continents worlds have about 2.5× vanilla's share of it, so the world-wide count stays near vanilla.
  - Ocean ruins: 4× density.
  - Everything else (villages, temples, outposts, shipwrecks, mineshafts and so on): 2× density, to compensate for the smaller share of land. Strongholds are unchanged. Pillager outposts' keep-away distance from villages shrinks with the denser village grid (10 → 7 chunks), so outposts double too instead of being crowded out by villages.
  - Plus cities on land: large plains towns built from village pieces, with a denser street grid, more houses and no farms. Three in five are abandoned (`oceandepths:abandoned_city`): the same layout built from zombie-village pieces, with zombie villagers, cobwebs, missing doors and torches, and no iron golems. The rest are inhabited (`oceandepths:city`), with villagers and iron golems.
- **Spawn.** If vanilla's 2,048-block spawn search finds only ocean, which happens on some Continents seeds, the search widens until it finds land.
- **Ocean decoration.** Denser kelp, coral and icebergs. Vanilla biomes are not modified, so the decoration of other world types (trees, flowers, ores, icebergs) stays exactly as in vanilla.
- **Treasure maps and locate.** Buried treasure maps and `/locate` reach at least 200 chunks (3,200 blocks) for structures placed per chunk (buried treasure, mineshafts), because the nearest buried treasure can be across open ocean: vanilla's 50-chunk treasure-map search comes up empty for about a quarter of Continents shipwrecks. Structures placed on a grid already search thousands of chunks in vanilla and are unchanged.

## Commands (operators)

- `/oceandepths map [block_radius] [blocks_per_pixel]`: renders a biome map PNG of a large area around you, straight from the generator noise, without generating chunks. It is saved to `<world>/oceandepths/`, and the ocean percentages and how far the ocean is from land are printed in chat. Defaults: radius 8192, 32 blocks per pixel.
- `/oceandepths stats [chunk_radius]`: generates the chunks around you and reports how much of the real terrain surface is water, with the ocean biome breakdown. Chunks load a batch at a time across server ticks, so the server keeps running; `/oceandepths stats stop` cancels.
- `/oceandepths relief [block_radius] [blocks_per_pixel]`: renders a shaded height map (sea-floor depth and land elevation) from the generator noise and prints the land share, how much land is within 3 blocks of sea level, the mean water depth and the highest point. Defaults: radius 2048, 8 blocks per pixel.
- `/oceandepths section [half_length] [blocks_per_pixel] [north_south]`: renders a vertical cross-section through where you stand (east-west, or north-south if you add the word `north_south`), showing stone, water, lava and air, and counts any overhanging land. Defaults: 512 blocks each way, 1 block per pixel.
- `/oceandepths sample <density_function> [block_radius] [step]`: prints the mean, minimum, percentiles and maximum of a density function, such as `oceandepths:continents/continents`, over an area at sea level. For tuning the data files.
- `/oceandepths structures <structure> [block_radius]`: counts how many of a structure (for example `minecraft:monument`) would generate in a square around you, using the world's own placement grid and the same checks as `/locate`, without generating chunks. Where structures share a placement grid (village types, inhabited and abandoned cities), it picks between them as world generation does. Default radius 16384.
- `/scan [radius]`, `/scan stop`, `/scan status`: generates chunks and streams them to your client so map mods (for example Xaero's World Map) can record them without you travelling. Chunks inside your normal view distance stay loaded on your client when the scan moves on. Changing dimension stops the scan.

## How it works

| Piece | Where |
|---|---|
| World type entry and its translation | `data/oceandepths/worldgen/world_preset/continents.json`, `data/minecraft/tags/worldgen/world_preset/normal.json`, `assets/oceandepths/lang/en_us.json` |
| Noise settings (vanilla overworld rewired to the new terrain) | `data/oceandepths/worldgen/noise_settings/continents.json` |
| Continentalness, island chains, seamounts, mushroom islands, island erosion, sea floor | `data/oceandepths/worldgen/density_function/continents/*.json`, `data/oceandepths/worldgen/noise/*.json` |
| Terrain splines (`offset`, `factor`, `jaggedness`, `depth`, `sloped_cheese`) | vanilla 26.4 splines, reading `oceandepths:continents/continents` and `oceandepths:continents/erosion`. `offset`'s ocean floor is reshaped into a steady slope. |
| Biome layout | `ContinentsBiomeSource`: vanilla overworld parameters with narrower cold and frozen ocean temperature bands |
| Structure density | `ContinentsStructures` and `ChunkGeneratorMixin` rescale structure placement when a Continents overworld is created |
| Treasure map and locate range | `ContinentsStructures.searchRadius`, called from `ChunkGeneratorMixin` |
| Spawn fallback | `SpawnSearch` and `NoiseBasedChunkGeneratorMixin` |
| Ocean decoration | `ContinentsDecoration` gives Continents generators their own view of the biome feature lists, with the `data/oceandepths/worldgen/placed_feature/*` features added |

The mod never overrides vanilla's own worldgen files or adds features to vanilla biomes, and every hook checks for a Continents generator first, which is why other world types stay vanilla.

## Engineering notes

- **Decoration without side effects.** A feature's random seed is its position in the generator's feature list, so adding kelp to ocean biomes the usual way would have moved ores and trees in every world type. Continents generators get their own copy of the lists instead.
- **Shared structure settings.** Structure placement is global to all world types. The mod rescales copies when a Continents world is created and leaves the originals alone. Density per area goes with 1/spacing², so spacing is divided by √multiplier.
- **Measured, not guessed.** Monuments only generate in deep ocean, and Continents has about 2.5× vanilla's share of it, so halving their density still left too many. Counting them over 6 seeds led to ×0.4, which gives 0.97× vanilla's count.
- **Proving Default is unchanged.** Two vanilla runs of the same seed already differ block for block, because decoration depends on the order chunks load. The tests compare the generator's inputs (structure placement and feature order) instead of saved worlds.
- **Maps without chunks.** `/oceandepths map` samples the noise directly on background threads and finds each ocean point's distance to land with an exact Euclidean distance transform.

## Tuning

The ocean share is set in `density_function/continents/base.json`:

`base = clamp(1.2 * macro + 0.25 * vanilla_continentalness - 0.21, -1, 1)`

- Raise the `-0.21` bias toward 0 for more land, or lower it for more ocean (each 0.01 is about 1% of the surface).
- Raise the `0.25` detail weight for more ragged coastlines and more coastal islands.
- Change `noise/continents_macro.json` `base_octave` to change continent size: -11 gives ~8k-block features, -10 halves that, -12 doubles it.

Islands are added on top of `base` (in `raw.json`) and shaped by `continents.json`, a spline that steepens the coast. In `island_chains.json`, the `-0.19` in the crest formula decides how much of each undersea range breaks the surface: lower it for fewer, smaller islands and emptier oceans, raise it for more. The `0.35` in `seamounts.json` does the same for lone seamounts (higher means fewer). `spec.md` documents every term.

If you change how much of the world is ocean, re-measure with `/oceandepths map` and adjust the cold and frozen ocean thresholds in `ContinentsBiomeSource` to match. Check island shapes with `/oceandepths relief` and `/oceandepths section`.

## Building

Requires JDK 25 or newer: `./gradlew build`. The jar is written to `build/libs/`.

`./gradlew build` also runs the tests, which GitHub Actions runs on every push:

- Unit tests (`./gradlew test`, `src/test`) cover the plain arithmetic in `com.oceandepths.logic`: structure placement rescaling and the distance transform behind `/oceandepths map`.
- In-game tests (`./gradlew runGameTest`, `src/gametest`) start a headless server, build Continents and Default generators from its registries with fixed seeds, and sample their noise without generating chunks. They check the acceptance criteria in `spec.md`: ocean share and width, cold ocean share, ocean biomes under water, islands that don't overhang the sea, structure placement and density, spawn on land, decoration only in Continents worlds, and Default staying vanilla. Each test logs what it measured.

## License

MIT. See [LICENSE](LICENSE).
