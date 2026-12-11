#CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.


This project is meant to construct a minecraft mod that alters world generation. This mod will be run using the fabric mod loader, and will have access to the fabric api. This mod is intended to run on minecraft java version 26.4. 

The main world generation change this mod is intended to make is to make ocean biomes a lot more common. The goal is to make oceans twice as a percentage of total surface area. This does not include cold oceans, they should remain just as rare as they are, but all other ocean biome types should be twice as common. In addition, ocean monument spawns should be halved so they remain just as common as they are in vanilla minecraft, while all other structure spawns should double to compensate for the larger oceans. Ocean ruin spawns should be quadrupled.

The overall aim is pre-1.7 style generation: continents and archipelagos separated by oceans thousands of blocks wide, rather than modern generation where land dominates and oceans read as large lakes. Like TerraForged or Biomes O' Plenty, the mod changes terrain and biome generation itself rather than adding structures or floating islands on top of vanilla terrain.

All of this is an opt-in world type, **Continents** (`oceandepths:continents`), chosen under World Type on the Create New World screen (`level-type=oceandepths\:continents` on a dedicated server). Default and the other vanilla world types must stay vanilla. Do not override `data/minecraft/worldgen/...` files, and do not add mixins that change generation for every world type. Gate per-world behaviour on `ContinentsWorldType.isContinents(generator)`.

See `spec.md` for the full design and `README.md` for user-facing docs.

Implementation notes:
- Toolchain: Minecraft 26.4 is unobfuscated, so there are no mappings. The build uses the `net.fabricmc.fabric-loom` plugin with `implementation` dependencies and needs JDK 25. The access widener uses the `official` namespace.
- World type: `data/oceandepths/worldgen/world_preset/continents.json`, added to the `#minecraft:normal` world-preset tag. Its translation key is `generator.oceandepths.continents`.
- Terrain: `noise_settings/continents.json` is vanilla overworld rewired to `density_function/continents/*`. `continents.json` is the new continentalness: low-frequency `continents_macro` noise plus vanilla continentalness as coastline detail, with ocean and mushroom islands in open ocean. `offset`, `factor`, `jaggedness`, `depth`, `sloped_cheese`, `final_density`, `chunk_surface_level` and `preliminary_surface_level` are vanilla 26.4 copies that read it, and `offset` adds deep-ocean sea-floor relief. Biomes and terrain read the same field, so ocean biomes are always actual water.
- Ocean share is tuned by the bias in `density_function/continents/base.json` (about 1% of the surface per 0.01).
- Biomes: `ContinentsBiomeSource` registers the multi-noise preset `oceandepths:continents`, which is vanilla overworld with narrower frozen/cold ocean temperature bands, so cold oceans keep their vanilla world share. The thresholds are temperature-noise quantiles, so re-derive them whenever the ocean share changes. The access widener opens `Preset.BY_NAME` and `SourceProvider`.
- Structures: `ChunkGeneratorMixin` calls `ContinentsStructures.adjust` on `ChunkGenerator.createState`. In Continents worlds random-spread placements are rescaled by area (spacing / sqrt(multiplier)): monuments ×0.5, ocean ruins ×4, the mod's own sets ×1, everything else ×2, strongholds unchanged. Other world types drop the mod's own structure sets.
- Spawn: `NoiseSpawnFinderMixin` and `SpawnSearch` widen the spawn search past vanilla's 2048 blocks when vanilla found only ocean.
- Ocean decoration placed features reuse vanilla's kelp, warm-ocean vegetation and packed iceberg features and start with the `oceandepths:continents_only` placement filter, because biome feature lists are shared across world types.
- Measure changes with `/oceandepths map` (noise-only biome map PNG plus ocean percentages) and `/oceandepths stats` (real chunks).
