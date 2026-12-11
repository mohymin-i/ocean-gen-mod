---
name: Ocean Depths Mod Architecture
description: Mod structure, entry points, mixin targets, and vanilla baseline values for the ocean-expansion Fabric mod targeting MC 1.21.11
type: project
---

Ocean Depths mod (com.oceandepths) for Minecraft 1.21.11 on Fabric. Rewritten 2026-12-10 as an opt-in
"Continents" world type (pre-1.7 style: continents separated by oceans thousands of blocks wide).
The old global OverworldBiomeBuilderMixin / NoiseRouterDataMixin / vanilla density-function and
structure_set overrides / island features were removed.

**Why:** Understanding the architecture accelerates future reviews.

**How to apply:** Reference these details when reviewing changes or debugging. Default and other vanilla
world types must stay vanilla; everything is gated on `ContinentsWorldType.isContinents(generator)`
(NoiseBasedChunkGenerator with noise settings `oceandepths:continents`).

## Entry point
- `com.oceandepths.OceanDepths`: registers the biome preset, the `oceandepths:continents_only` placement
  filter, Continents-only ocean decorations, and the `/scan` and `/oceandepths map|stats` commands.

## Data
- World preset `oceandepths:continents` (in `#minecraft:normal`). Lang key `generator.oceandepths.continents`.
- Noise settings `oceandepths:continents` = vanilla overworld rewired to `density_function/continents/*`.
- `continents/base.json`: clamp(1.2*macro + 0.25*vanilla_continents - 0.20). The bias sets the ocean share.
- Multi-noise preset `oceandepths:continents` (Java, `ContinentsBiomeSource`): vanilla with frozen ocean
  T<-0.56 and cold ocean -0.56..-0.315 (vanilla -0.45 and -0.45..-0.15).

## Mixins
- `ChunkGeneratorMixin` -> `ChunkGenerator.createState` RETURN -> `ContinentsStructures.adjust`
- `ClimateMixin` -> `Climate.findSpawnPosition` RETURN -> `SpawnSearch` fallback past 2048 blocks
- `LocateCommandMixin` -> `LocateCommand` (/locate structure radius 100 -> 1000 chunks; global)

## Access widener (`oceandepths.accesswidener`)
- `MultiNoiseBiomeSourceParameterList$Preset.BY_NAME` (accessible+mutable), `$Preset$SourceProvider`
- `ChunkGeneratorStructureState.possibleStructureSets` (accessible+mutable)
- `StructurePlacement` locateOffset/frequencyReductionMethod/frequency/salt/exclusionZone

## Vanilla structure set baselines, 1.21.11 (spacing/separation, frequency)
- ocean_monuments 32/5, ocean_ruins 20/8, shipwrecks 24/4, villages 34/8, ruined_portals 40/15,
  desert_pyramids/igloos/jungle_temples/swamp_huts 32/8, pillager_outposts 32/8 freq 0.2 (exclusion
  from villages), trail_ruins 34/8, trial_chambers 34/12, woodland_mansions 80/20, ancient_cities 24/8,
  buried_treasures and mineshafts spacing 1 with frequency 0.01 and 0.004.
- Continents rescale: spacing/sqrt(m); m = monuments 0.5 (32->45), ocean ruins 4 (20->10), others 2
  (e.g. villages 34->24), spacing-1 sets get frequency*m. Strongholds unchanged.

## Measured (6 seeds, 65k-block windows, step 128)
- Vanilla: ocean biomes 30.0% (non-cold 19.5, cold 6.6, frozen 3.9), mean distance from water to land ~274 blocks.
- Continents (bias -0.20): 49.0% (non-cold 38.4, cold 6.55, frozen 4.0, mushroom 0.18), mean distance to land ~1097 blocks.
