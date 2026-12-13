# Ocean Depths

Fabric mod for Minecraft Java 26.4 that adds a **Continents** world type: pre-1.7 style generation, with continents and archipelagos separated by oceans thousands of blocks wide, instead of modern generation where land dominates and oceans are closer to large lakes.

The mod changes the terrain generator itself (continentalness, terrain shape and biome layout) the way world-generation mods such as TerraForged do. It does not just place structures or floating islands on top of vanilla terrain.

## Using it

- **Singleplayer:** Create New World → More → **World Type: Continents**.
- **Dedicated server:** set `level-type=oceandepths\:continents` in `server.properties` before the world is first generated.

Default, Large Biomes, Amplified and the other vanilla world types are unchanged. Existing worlds keep their original generator.

## What Continents changes

Figures come from sampling 6 seeds over 65,536 × 65,536 blocks each, compared with vanilla on the same seeds and areas.

| | Vanilla | Continents |
|---|---|---|
| Ocean biomes (total) | 30% | ~49% |
| Non-cold oceans (ocean, deep, lukewarm, warm) | 19.5% | ~2× vanilla |
| Cold and frozen oceans | 10.5% | about the same as vanilla |
| Average distance from open water to land | ~270 blocks | ~1,100 blocks |
| Farthest point from land | ~1,300 blocks | 4,200 to 5,800 blocks |

- **Continent-scale terrain.** A new continentalness field combines a very low-frequency continent noise (8,192-block base wavelength) with vanilla's continentalness as coastline detail. Terrain and biomes both read it, so oceans are real water and continents have real coasts, beaches, rivers and inland mountains.
- **Open-ocean islands.** Small islands rise from the sea floor far from the continents and get normal climate-based biomes (beach, jungle, forest, snowy...). Rare mushroom-field islands appear in the deep ocean, at about the vanilla rate.
- **Sea-floor relief.** Deep-ocean floors get seamounts and trenches, so the wide oceans are not flat plains.
- **Ocean temperatures.** Cold and frozen oceans keep roughly their vanilla share of the world. The rest of the extra ocean is temperate, lukewarm or warm.
- **Structures,** scaled per unit area in Continents worlds only:
  - Ocean monuments: half the density per area, so with about twice as much deep ocean the world-wide count stays near vanilla.
  - Ocean ruins: 4× density.
  - Everything else (villages, temples, outposts, shipwrecks, mineshafts and so on): 2× density, to compensate for the smaller share of land. Strongholds are unchanged. Pillager outposts' keep-away distance from villages shrinks with the denser village grid (10 → 7 chunks), so outposts double too instead of being crowded out by villages.
  - Plus an `oceandepths:city` structure on land: a large plains town built from village pieces, with a denser street grid, more houses and no farms.
- **Spawn.** If vanilla's 2,048-block spawn search finds only ocean (about 1 seed in 13 for Continents), the search widens until it finds land.
- **Ocean decoration.** Denser kelp, coral and icebergs. Vanilla biomes are not modified, so the decoration of other world types (trees, flowers, ores, icebergs) stays exactly as in vanilla.
- **Treasure maps and locate.** Buried treasure maps and `/locate` reach at least 200 chunks (3,200 blocks) for structures placed per chunk (buried treasure, mineshafts), because the nearest buried treasure can be across open ocean: vanilla's 50-chunk treasure-map search comes up empty for about a quarter of Continents shipwrecks. Structures placed on a grid already search thousands of chunks in vanilla and are unchanged.

## Commands (operators)

- `/oceandepths map [block_radius] [blocks_per_pixel]`: renders a biome map PNG of a large area around you, straight from the generator noise, without generating chunks. It is saved to `<world>/oceandepths/` and the ocean percentages are printed in chat. Defaults: radius 8192, 32 blocks per pixel.
- `/oceandepths stats [chunk_radius]`: generates the chunks around you and reports how much of the real terrain surface is water, with the ocean biome breakdown. Chunks load a batch at a time across server ticks, so the server keeps running; `/oceandepths stats stop` cancels.
- `/scan [radius]`, `/scan stop`, `/scan status`: generates chunks and streams them to your client so map mods (for example Xaero's World Map) can record them without you travelling.

## How it works

| Piece | Where |
|---|---|
| World type entry and its translation | `data/oceandepths/worldgen/world_preset/continents.json`, `data/minecraft/tags/worldgen/world_preset/normal.json`, `assets/oceandepths/lang/en_us.json` |
| Noise settings (vanilla overworld rewired to the new terrain) | `data/oceandepths/worldgen/noise_settings/continents.json` |
| Continentalness, islands, mushroom islands, sea floor | `data/oceandepths/worldgen/density_function/continents/*.json`, `data/oceandepths/worldgen/noise/*.json` |
| Terrain splines (`offset`, `factor`, `jaggedness`, `depth`, `sloped_cheese`) | vanilla 26.4 splines, reading `oceandepths:continents/continents` |
| Biome layout | `ContinentsBiomeSource`: vanilla overworld parameters with narrower cold and frozen ocean temperature bands |
| Structure density | `ContinentsStructures` and `ChunkGeneratorMixin` rescale structure placement when a Continents overworld is created |
| Treasure map and locate range | `ContinentsStructures.searchRadius`, called from `ChunkGeneratorMixin` |
| Spawn fallback | `SpawnSearch` and `NoiseBasedChunkGeneratorMixin` |
| Ocean decoration | `ContinentsDecoration` gives Continents generators their own view of the biome feature lists, with the `data/oceandepths/worldgen/placed_feature/*` features added |

The mod never overrides vanilla's own worldgen files or adds features to vanilla biomes, and every hook checks for a Continents generator first, which is why other world types stay vanilla.

## Tuning

The main knobs are in `density_function/continents/base.json`:

`continentalness = clamp(1.2 * macro + 0.25 * vanilla_continentalness - 0.20, -1, 1)`

- Raise the `-0.20` bias toward 0 for more land, or lower it for more ocean (each 0.01 is about 1% of the surface).
- Raise the `0.25` detail weight for more ragged coastlines and more coastal islands.
- Change `noise/continents_macro.json` `base_octave` to change continent size: -11 gives ~8k-block features, -10 halves that, -12 doubles it.

If you change how much of the world is ocean, re-measure with `/oceandepths map` and adjust the cold and frozen ocean thresholds in `ContinentsBiomeSource` to match.

## Building

Requires JDK 25 or newer: `./gradlew build`. The jar is written to `build/libs/`.

## License

CC0-1.0
