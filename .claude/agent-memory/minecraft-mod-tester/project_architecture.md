---
name: Ocean Depths Mod Architecture
description: Mod structure, entry points, mixin targets, and vanilla baseline values for the ocean-expansion Fabric mod targeting MC 26.4
type: project
---

Ocean Depths mod (com.oceandepths) for Minecraft 26.4 on Fabric (ported from 1.21.11 on 2026-12-10;
26.4 is unobfuscated, Loom `net.fabricmc.fabric-loom`, JDK 25). Rewritten 2026-12-10 as an opt-in
"Continents" world type (pre-1.7 style: continents separated by oceans thousands of blocks wide).
The old global OverworldBiomeBuilderMixin / NoiseRouterDataMixin / vanilla density-function and
structure_set overrides / island features were removed.

**Why:** Understanding the architecture accelerates future reviews.

**How to apply:** Reference these details when reviewing changes or debugging. Default and other vanilla
world types must stay vanilla; everything is gated on `ContinentsWorldType.isContinents(generator)`
(NoiseBasedChunkGenerator with noise settings `oceandepths:continents`).

## Entry point
- `com.oceandepths.OceanDepths`: registers the biome preset, the `oceandepths:continents_only` placement
  filter, Continents-only ocean decorations, the command chunk ticket, and the `/scan` and
  `/oceandepths map|stats|relief|section|sample|structures` commands.

## Data
- World preset `oceandepths:continents` (in `#minecraft:normal`). Lang key `generator.oceandepths.continents`.
- Noise settings `oceandepths:continents` = vanilla overworld rewired to `density_function/continents/*`.
- `continents/base.json`: clamp(1.2*macro + 0.25*vanilla_continents - 0.21). The bias sets the ocean share.
- `continents/continents.json` = spline(`raw`), steepest at the coast; `raw` = base + island_uplift +
  open_ocean_weight*mushroom_islands; island_uplift = island_weight*max(island_chains, seamounts).
  island_chains = domain-warped ridge noise (undersea ranges; highest crests are island chains).
- `continents/erosion.json`: vanilla erosion lowered on island cores; read by the router, offset, factor,
  jaggedness. `offset` ocean section slopes steadily from deep floor to coast (vanilla: two flat terraces).
- Island shape checks: `/oceandepths relief` and `/oceandepths section` (islands must stand on sloping
  undersea ridges, 0 undercut columns). Mushroom islands keep vanilla's steep-walled plateau on purpose.
- Multi-noise preset `oceandepths:continents` (Java, `ContinentsBiomeSource`): vanilla with frozen ocean
  T<-0.56 and cold ocean -0.56..-0.315 (vanilla -0.45 and -0.45..-0.15).

## Mixins (all gated on Continents)
- `ChunkGeneratorMixin` -> `ChunkGenerator.createState` RETURN -> `ContinentsStructures.adjust`; and
  `@WrapMethod findNearestMapStructure` -> search radius at least 200 chunks for per-chunk sets
  (`ContinentsStructures.searchRadius`; treasure maps and /locate).
- `NoiseBasedChunkGeneratorMixin` -> `getOrigin`, wraps `NoiseSpawnFinder.findSpawnPosition` ->
  `SpawnSearch` fallback past 2048 blocks (a point is land when some `spawn_target` entry has zero fitness)

## Access widener (`oceandepths.accesswidener`, `accessWidener v2 official`)
- `MultiNoiseBiomeSourceParameterList$Preset.BY_NAME` (accessible+mutable), `$Preset$SourceProvider`
- `ChunkGeneratorStructureState.possibleStructureSets` (accessible+mutable)
- `AbstractSpreadingStructurePlacement` frequencyReductionMethod/frequency/salt/exclusionZone
- `ChunkGenerator.generationSettingsGetter` and `featuresPerStep` (accessible+mutable; ContinentsDecoration)

## Vanilla structure set baselines, 26.4 (same as 1.21.11 plus abandoned_camp 37/8)
- ocean_monuments 32/5, ocean_ruins 20/8, shipwrecks 24/4, villages 34/8, ruined_portals 40/15,
  desert_pyramids/igloos/jungle_temples/swamp_huts 32/8, pillager_outposts 32/8 freq 0.2 (exclusion
  from villages), trail_ruins 34/8, trial_chambers 34/12, woodland_mansions 80/20, ancient_cities 24/8,
  buried_treasures and mineshafts spacing 1 with frequency 0.01 and 0.004.
- The mod's own set `oceandepths:cities` (96/24, never rescaled): `city` weight 2, `abandoned_city` weight 3
  (same biomes, so the set's weighted pick makes 3 in 5 abandoned). Check a city with zombie_villager vs
  villager counts after forceloading it; `/locate` is exact (it generates structure starts to check).
- Continents rescale: spacing/sqrt(m); m = monuments 0.4 (32->51), ocean ruins 4 (20->10), others 2
  (e.g. villages 34->24), spacing-1 sets get frequency*m. Strongholds unchanged.

## 26.4 data format notes
- Density functions: left/right/input fields, `cache`, `noise` with shift_x/shift_z, `gradient`, `upscale`.
- Noise files: amplitude_modifiers/base_amplitude/base_octave/octave_count (base_amplitude from NormalNoise parity math).
- Spawn entries need `count` (int provider); configured features live in `worldgen/feature`.

## Measured 2026-12-14 on 26.4 (seeds 1, 2, 3, 42, 12345, 987654321; 65,536-block squares at (0,0), 32-block pixels; `/oceandepths map` + `structures`)
- Vanilla: ocean 29.8% (non-cold 19.8, cold 6.8, frozen 3.2, deep 9.6, mushroom 0.14); ocean-to-land mean 153 blocks, max 820-1312.
- Continents (base bias -0.21, island chains, mushroom threshold 0.48): ocean 50.0% (non-cold 40.5, cold 6.3,
  frozen 3.2, deep 23.6, mushroom 0.14); ocean-to-land mean 554, max 2401-3497; monuments 0.97x vanilla (x0.4 per area).
- Before the island rework (commit 984a4fa): ocean-to-land mean 764, max 3330-3836; monuments x0.5 gave 1.17x
  (1.26x after the rework, since deep ocean grew to 2.5x vanilla).

## Older measurement (6 seeds, 65k-block windows, step 128; measured on 1.21.11; coarser method, not comparable)
- Vanilla: ocean biomes 30.0% (non-cold 19.5, cold 6.6, frozen 3.9), mean distance from water to land ~274 blocks.
- Continents (bias -0.20): 49.0% (non-cold 38.4, cold 6.55, frozen 4.0, mushroom 0.18), mean distance to land ~1097 blocks.
- 26.4 seed 42 `/oceandepths map` matches 1.21.11 within 0.1% (46.5% ocean; non-cold 42.3, cold 2.8, frozen 1.4).
  Default world same seed: 30.2% (non-cold 25.8, cold 2.8, frozen 1.5).
