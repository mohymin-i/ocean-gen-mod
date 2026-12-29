package com.oceandepths.test;

import com.oceandepths.logic.DistanceTransform;
import com.oceandepths.logic.PlacementScaling;
import com.oceandepths.worldgen.ContinentsDecoration;
import com.oceandepths.worldgen.ContinentsOnlyFilter;
import com.oceandepths.worldgen.ContinentsStructures;
import com.oceandepths.worldgen.ContinentsWorldType;
import com.oceandepths.worldgen.SpawnSearch;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.WorldPresetTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.NoiseSpawnFinder;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SpawnTargetPoint;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySamplerSet;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.IntStream;

/**
 * In-game tests for the Continents world type, run on a headless server by
 * ./gradlew runGameTest (and ./gradlew build).
 *
 * Most tests build Continents and Default overworld generators from the
 * server's registries with fixed seeds and sample their noise directly, the
 * way the /oceandepths measuring commands do. No chunks are generated, so the
 * results are deterministic and the whole suite takes seconds. Each test logs
 * what it measured, so a failure shows how far off the numbers are.
 */
public class OceanDepthsGameTests {

    private static final Logger LOGGER = LoggerFactory.getLogger("oceandepths-test");

    private static final ResourceKey<WorldPreset> CONTINENTS = ContinentsWorldType.WORLD_PRESET;
    private static final ResourceKey<WorldPreset> DEFAULT = WorldPresets.NORMAL;

    /** Biome surveys: a square 2 x SURVEY_RADIUS blocks wide, one sample every SURVEY_STEP blocks, for each seed. */
    private static final long[] SURVEY_SEEDS = {1L, 42L};
    private static final int SURVEY_RADIUS = 32768;
    private static final int SURVEY_STEP = 128;

    /** Seeds whose world spawn must be on land. On seeds 23 and 48 vanilla's search finds only sea. */
    private static final long[] SPAWN_SEEDS = {1L, 2L, 3L, 4L, 5L, 23L, 42L, 48L, 12345L};

    // -----------------------------------------------------------------------
    // Setup
    // -----------------------------------------------------------------------

    /** Forces every mixin to apply now, so a broken injection point fails the run. */
    @GameTest
    public void allMixinsApply(GameTestHelper helper) {
        MixinEnvironment.getCurrentEnvironment().audit();
        helper.succeed();
    }

    /** Every /oceandepths subcommand starts, and finishes with its result rather than an error. */
    @GameTest(maxTicks = 600)
    public void commandsReportTheirResults(GameTestHelper helper) {
        java.util.Map<String, String> expected = java.util.Map.of(
            "oceandepths map 256 64", "Saved ",
            "oceandepths relief 64 16", "Saved ",
            "oceandepths section 16 1 north_south", "Saved ",
            "oceandepths sample oceandepths:continents/continents 64 32", "oceandepths:continents/continents: mean ",
            "oceandepths stats 1", "Ocean Depths stats ",
            // The test world is flat, so what it can place varies; a missing structure must be reported.
            "oceandepths structures oceandepths:no_such_structure", "Unknown structure ");
        java.util.Map<String, List<String>> replies = new java.util.HashMap<>();
        for (String command : expected.keySet()) {
            List<String> messages = java.util.Collections.synchronizedList(new ArrayList<>());
            replies.put(command, messages);
            net.minecraft.commands.CommandSource listener = new net.minecraft.commands.CommandSource() {
                @Override
                public void sendSystemMessage(net.minecraft.network.chat.Component message) {
                    messages.add(message.getString());
                }

                @Override
                public boolean acceptsSuccess() {
                    return true;
                }

                @Override
                public boolean acceptsFailure() {
                    return true;
                }

                @Override
                public boolean shouldInformAdmins() {
                    return false;
                }
            };
            var server = helper.getLevel().getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(listener)
                .withLevel(helper.getLevel()).withPosition(helper.absoluteVec(net.minecraft.world.phys.Vec3.ZERO)), command);
        }
        helper.succeedWhen(() -> expected.forEach((command, start) -> helper.assertTrue(
            replies.get(command).stream().anyMatch(message -> message.startsWith(start)),
            "/" + command + " replied " + replies.get(command))));
    }

    /** Continents is listed with the normal world types, and only its overworld uses the mod's generation. */
    @GameTest
    public void continentsIsAnOptInWorldType(GameTestHelper helper) {
        HolderLookup.RegistryLookup<WorldPreset> presets = registries(helper).lookupOrThrow(Registries.WORLD_PRESET);
        Holder.Reference<WorldPreset> continents = presets.getOrThrow(CONTINENTS);
        helper.assertTrue(continents.is(WorldPresetTags.NORMAL), "Continents is not in #minecraft:normal, so it is missing from World Type");
        helper.assertTrue(ContinentsWorldType.isContinents(overworld(continents.value())), "the Continents preset's overworld is not a Continents generator");

        List<String> others = new ArrayList<>();
        presets.listElements().filter(preset -> !preset.is(CONTINENTS)).forEach(preset -> {
            others.add(preset.key().identifier().toString());
            preset.value().overworld().ifPresent(stem -> helper.assertTrue(!ContinentsWorldType.isContinents(stem.generator()),
                preset.key().identifier() + " uses Continents generation"));
        });
        helper.assertTrue(others.contains("minecraft:normal"), "no Default world preset among " + others);
        helper.assertTrue(!ContinentsWorldType.isContinents(helper.getLevel().getChunkSource().getGenerator()), "the test level is a Continents world");
        helper.succeed();
    }

    // -----------------------------------------------------------------------
    // Biomes
    // -----------------------------------------------------------------------

    /**
     * The Continents biome parameters are vanilla's with only the frozen, cold
     * and temperate ocean temperature bands moved: at every climate point a land
     * biome is unchanged, and an ocean is the ocean vanilla picks for the
     * same band of the new thresholds.
     */
    @GameTest
    public void onlyOceanTemperatureBandsChange(GameTestHelper helper) {
        HolderLookup.RegistryLookup<MultiNoiseBiomeSourceParameterList> lists = registries(helper).lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
        Climate.ParameterList<Holder<Biome>> continents = lists.getOrThrow(
            ResourceKey.create(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST, ContinentsWorldType.ID)).value().parameters();
        Climate.ParameterList<Holder<Biome>> vanilla = lists.getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD).value().parameters();
        helper.assertValueEqual(continents.values().size(), vanilla.values().size(), "number of biome parameter entries");

        float[] temperatureEdges = {-0.56F, -0.45F, -0.315F, -0.15F, 0.2F, 0.55F};
        float[] continentalnessEdges = {-1.05F, -0.455F, -0.19F, -0.11F, 0.03F, 0.3F};
        RandomSource random = RandomSource.create(7L);
        int land = 0;
        int ocean = 0;
        int moved = 0;
        for (int i = 0; i < 100_000; i++) {
            float t = random.nextFloat() * 2.0F - 1.0F;
            float h = random.nextFloat() * 2.0F - 1.0F;
            float c = random.nextFloat() * 2.2F - 1.2F;
            float e = random.nextFloat() * 2.0F - 1.0F;
            float w = random.nextFloat() * 2.0F - 1.0F;
            if (near(t, temperatureEdges) || near(c, continentalnessEdges)) {
                continue;
            }
            Holder<Biome> vanillaBiome = vanilla.findValue(Climate.target(t, h, c, e, 0.0F, w));
            Holder<Biome> continentsBiome = continents.findValue(Climate.target(t, h, c, e, 0.0F, w));
            Holder<Biome> expected = vanillaBiome;
            if (vanillaBiome.is(BiomeTags.IS_OCEAN)) {
                ocean++;
                expected = vanilla.findValue(Climate.target(vanillaOceanTemperature(t), h, c, e, 0.0F, w));
                if (!sameBiome(expected, vanillaBiome)) {
                    moved++;
                }
            } else {
                land++;
            }
            if (!sameBiome(continentsBiome, expected)) {
                helper.fail(String.format(Locale.ROOT, "at T=%.3f C=%.3f: Continents gives %s, expected %s (vanilla %s)",
                    t, c, name(continentsBiome), name(expected), name(vanillaBiome)));
                return;
            }
        }
        LOGGER.info("Biome parameters: {} land and {} ocean climate points checked, {} oceans changed type", land, ocean, moved);
        helper.assertTrue(land > 10_000 && ocean > 10_000 && moved > 1_000, "too few points checked");
        helper.succeed();
    }

    /**
     * Ocean biomes cover about 50% of a Continents world against vanilla's 30%:
     * non-cold oceans double, cold and frozen ones keep their share. Measured:
     * 48.8% vs 29.8%, non-cold x1.97, cold and frozen x0.97.
     */
    @GameTest
    public void oceanShareMatchesTheDesign(GameTestHelper helper) {
        Shares continents = shares(helper, CONTINENTS);
        Shares vanilla = shares(helper, DEFAULT);
        LOGGER.info("Ocean shares, Continents: {}", continents);
        LOGGER.info("Ocean shares, Default:    {}", vanilla);
        helper.assertTrue(between(continents.ocean(), 0.45, 0.55), "Continents ocean share " + percent(continents.ocean()));
        helper.assertTrue(between(vanilla.ocean(), 0.25, 0.35), "Default ocean share " + percent(vanilla.ocean()) + ": the survey itself is off");
        double nonCold = continents.nonColdOcean() / vanilla.nonColdOcean();
        double cold = continents.coldOcean() / vanilla.coldOcean();
        helper.assertTrue(between(nonCold, 1.75, 2.25), String.format(Locale.ROOT, "non-cold oceans x%.2f vanilla, expected about x2", nonCold));
        helper.assertTrue(between(cold, 0.8, 1.2), String.format(Locale.ROOT, "cold and frozen oceans x%.2f vanilla, expected about x1", cold));
        double mushroom = continents.mushroom() / vanilla.mushroom();
        helper.assertTrue(between(mushroom, 0.5, 2.0), String.format(Locale.ROOT, "mushroom fields x%.2f vanilla", mushroom));
        helper.succeed();
    }

    /**
     * Oceans are wide: the average ocean sample is several times farther from
     * land than in vanilla. Measured at 128-block resolution: mean 613 blocks
     * (vanilla 221), widest 3,013 (vanilla 1,000).
     */
    @GameTest
    public void oceansAreThousandsOfBlocksWide(GameTestHelper helper) {
        double[] continents = distanceToLand(helper, CONTINENTS);
        double[] vanilla = distanceToLand(helper, DEFAULT);
        LOGGER.info(String.format(Locale.ROOT, "Distance from ocean to land: Continents mean %.0f max %.0f, Default mean %.0f max %.0f blocks",
            continents[0], continents[1], vanilla[0], vanilla[1]));
        helper.assertTrue(continents[0] >= 2.5 * vanilla[0], String.format(Locale.ROOT,
            "mean distance to land %.0f blocks, vanilla %.0f", continents[0], vanilla[0]));
        helper.assertTrue(continents[1] >= 2000, String.format(Locale.ROOT, "the widest ocean reaches only %.0f blocks from land", continents[1]));
        helper.succeed();
    }

    /**
     * Biomes and terrain read the same continentalness, so an ocean biome is
     * almost always under water. Measured: 0.68% of ocean samples are dry
     * (vanilla 0.20%).
     */
    @GameTest
    public void oceanBiomesAreUnderWater(GameTestHelper helper) {
        double continents = dryOceanShare(helper, CONTINENTS);
        double vanilla = dryOceanShare(helper, DEFAULT);
        LOGGER.info(String.format(Locale.ROOT, "Ocean biome samples on dry land: Continents %.2f%%, Default %.2f%%", 100 * continents, 100 * vanilla));
        helper.assertTrue(continents <= 0.01, "ocean biome on dry land in " + percent(continents) + " of ocean samples");
        helper.succeed();
    }

    // -----------------------------------------------------------------------
    // Terrain
    // -----------------------------------------------------------------------

    /**
     * Coasts overhang the sea no more often than vanilla's. Vanilla's 3D
     * terrain noise leaves a few small overhangs on any coast (about 0.06% of
     * coast columns in both world types); the coastline spline must not add more.
     */
    @GameTest
    public void coastsOverhangNoMoreThanVanilla(GameTestHelper helper) {
        int[] continents = overhangingCoastColumns(helper, CONTINENTS);
        int[] vanilla = overhangingCoastColumns(helper, DEFAULT);
        LOGGER.info("Overhanging coast columns: Continents {} of {}, Default {} of {} (shape check: {} of {} and {} of {} solid blocks missed)",
            continents[0], continents[1], vanilla[0], vanilla[1], continents[2], continents[3], vanilla[2], vanilla[3]);
        helper.assertTrue(continents[1] >= 1000, "only " + continents[1] + " coast columns found");
        helper.assertTrue(continents[2] == 0 && vanilla[2] == 0, "the reconstructed terrain shape misses solid blocks the generator makes");
        double continentsRate = (double) continents[0] / continents[1];
        double vanillaRate = (double) vanilla[0] / vanilla[1];
        helper.assertTrue(continentsRate <= 1.5 * vanillaRate + 1.0e-4, String.format(Locale.ROOT,
            "%.3f%% of coast columns overhang the sea, vanilla %.3f%%", 100 * continentsRate, 100 * vanillaRate));
        helper.succeed();
    }

    /**
     * Islands far out at sea are the tops of undersea ridges and seamounts:
     * sections through them cross land, and none of it overhangs the water.
     */
    @GameTest
    public void openOceanIslandsStandOnTheSeaFloor(GameTestHelper helper) {
        DensityFunction terrain = terrainShape(helper, CONTINENTS);
        int islands = 0;
        int landColumns = 0;
        int overhanging = 0;
        for (long seed : SURVEY_SEEDS) {
            World world = world(helper, CONTINENTS, seed);
            for (int[] island : openOceanIslands(survey(helper, CONTINENTS, seed), 12)) {
                islands++;
                for (int offset = -192; offset <= 192; offset += 4) {
                    for (int axis = 0; axis < 2; axis++) {
                        int x = island[0] + (axis == 0 ? offset : 0);
                        int z = island[1] + (axis == 1 ? offset : 0);
                        TerrainColumn column = terrainColumn(world, terrain, x, z);
                        if (column.isSolid(world.seaLevel())) {
                            landColumns++;
                        }
                        if (overhangs(world, column)) {
                            overhanging++;
                        }
                    }
                }
            }
        }
        LOGGER.info("Open-ocean islands: {} islands, {} land columns in sections through them, {} overhanging", islands, landColumns, overhanging);
        helper.assertTrue(islands >= 8, "only " + islands + " open-ocean islands found");
        helper.assertTrue(landColumns >= islands * 4, "the sections found only " + landColumns + " land columns");
        helper.assertTrue(overhanging == 0, overhanging + " island columns overhang the sea");
        helper.succeed();
    }

    // -----------------------------------------------------------------------
    // Structures
    // -----------------------------------------------------------------------

    /** Placements are rescaled by area: monuments x0.4, ocean ruins x4, everything else x2, strongholds and the mod's cities unchanged. */
    @GameTest
    @SuppressWarnings("deprecation")
    public void continentsRescalesStructurePlacement(GameTestHelper helper) {
        HolderLookup.RegistryLookup<StructureSet> registry = registries(helper).lookupOrThrow(Registries.STRUCTURE_SET);
        ChunkGeneratorStructureState state = structureState(helper, world(helper, CONTINENTS, 1L));
        Map<ResourceKey<StructureSet>, Holder<StructureSet>> sets = byKey(registry, state);

        assertGrid(helper, sets, BuiltinStructureSets.VILLAGES, 24, 6);
        assertGrid(helper, sets, BuiltinStructureSets.OCEAN_MONUMENTS, 51, 8);
        assertGrid(helper, sets, BuiltinStructureSets.OCEAN_RUINS, 10, 4);
        assertGrid(helper, sets, BuiltinStructureSets.PILLAGER_OUTPOSTS, 23, 6);
        helper.assertValueEqual(spread(sets, BuiltinStructureSets.BURIED_TREASURES).frequency(), 0.02F, "buried treasure frequency");
        helper.assertValueEqual(spread(sets, BuiltinStructureSets.MINESHAFTS).frequency(), 0.008F, "mineshaft frequency");

        Holder<StructureSet> strongholds = sets.get(BuiltinStructureSets.STRONGHOLDS);
        helper.assertTrue(strongholds == registry.getOrThrow(BuiltinStructureSets.STRONGHOLDS), "strongholds were changed");
        ResourceKey<StructureSet> cities = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath("oceandepths", "cities"));
        helper.assertTrue(sets.get(cities) == registry.getOrThrow(cities), "cities are missing or were rescaled");

        // Outposts keep away from the rescaled village grid, by a radius that shrank with it.
        AbstractSpreadingStructurePlacement.ExclusionZone zone = spread(sets, BuiltinStructureSets.PILLAGER_OUTPOSTS).exclusionZone().orElseThrow();
        helper.assertValueEqual(zone.chunkCount(), 7, "outpost exclusion radius");
        helper.assertTrue(zone.otherSet() == sets.get(BuiltinStructureSets.VILLAGES), "outposts test against vanilla's village grid, not the rescaled one");

        // Every other vanilla grid doubles; salts and spread types never change.
        List<ResourceKey<StructureSet>> special = List.of(BuiltinStructureSets.OCEAN_MONUMENTS, BuiltinStructureSets.OCEAN_RUINS);
        int checked = 0;
        for (Map.Entry<ResourceKey<StructureSet>, Holder<StructureSet>> entry : sets.entrySet()) {
            if (!(registry.getOrThrow(entry.getKey()).value().placement() instanceof RandomSpreadStructurePlacement vanilla)
                || entry.getKey().identifier().getNamespace().equals("oceandepths")) {
                continue;
            }
            RandomSpreadStructurePlacement scaled = (RandomSpreadStructurePlacement) entry.getValue().value().placement();
            String name = entry.getKey().identifier().toString();
            helper.assertValueEqual(scaled.salt(), vanilla.salt(), name + " salt");
            helper.assertValueEqual(scaled.spreadType(), vanilla.spreadType(), name + " spread type");
            if (!special.contains(entry.getKey())) {
                PlacementScaling.Grid expected = PlacementScaling.rescale(
                    new PlacementScaling.Grid(vanilla.spacing(), vanilla.separation(), vanilla.frequency()), 2.0);
                helper.assertValueEqual(new PlacementScaling.Grid(scaled.spacing(), scaled.separation(), scaled.frequency()), expected, name);
                checked++;
            }
        }
        LOGGER.info("Continents structure placement: {} sets in the overworld, {} vanilla grids checked at x2", sets.size(), checked);
        helper.assertTrue(checked >= 10, "only " + checked + " x2 sets found");
        helper.succeed();
    }

    /** Default, Large Biomes and Amplified keep the registry's placements untouched and never get the mod's cities. */
    @GameTest
    public void otherWorldTypesKeepVanillaPlacement(GameTestHelper helper) {
        HolderLookup.RegistryLookup<StructureSet> registry = registries(helper).lookupOrThrow(Registries.STRUCTURE_SET);
        for (ResourceKey<WorldPreset> preset : List.of(WorldPresets.NORMAL, WorldPresets.LARGE_BIOMES, WorldPresets.AMPLIFIED)) {
            List<Holder<StructureSet>> sets = structureState(helper, world(helper, preset, 1L)).possibleStructureSets();
            helper.assertTrue(sets.size() >= 15, preset.identifier() + " has only " + sets.size() + " structure sets");
            for (Holder<StructureSet> set : sets) {
                Optional<ResourceKey<StructureSet>> key = set.unwrapKey();
                helper.assertTrue(key.isPresent() && registry.getOrThrow(key.get()) == set, preset.identifier() + " has a changed structure set");
                helper.assertTrue(!key.get().identifier().getNamespace().equals("oceandepths"), preset.identifier() + " has " + key.get().identifier());
            }
        }
        helper.succeed();
    }

    /**
     * Counting placements on the real grids, with frequency and exclusion
     * zones, gives the designed densities per area. Measured: villages x2.02,
     * outposts x2.07, monuments x0.39, ocean ruins x4.00, buried treasure x1.99.
     */
    @GameTest
    public void structureDensityPerAreaMatchesTheMultipliers(GameTestHelper helper) {
        HolderLookup.RegistryLookup<StructureSet> registry = registries(helper).lookupOrThrow(Registries.STRUCTURE_SET);
        ChunkGeneratorStructureState continents = structureState(helper, world(helper, CONTINENTS, 1L));
        ChunkGeneratorStructureState vanilla = structureState(helper, world(helper, DEFAULT, 1L));
        Map<ResourceKey<StructureSet>, Holder<StructureSet>> continentsSets = byKey(registry, continents);
        Map<ResourceKey<StructureSet>, Holder<StructureSet>> vanillaSets = byKey(registry, vanilla);

        record Expectation(ResourceKey<StructureSet> set, double multiplier, int radiusChunks) {
        }
        for (Expectation expectation : List.of(
            new Expectation(BuiltinStructureSets.VILLAGES, 2.0, 1024),
            new Expectation(BuiltinStructureSets.PILLAGER_OUTPOSTS, 2.0, 1024),
            new Expectation(BuiltinStructureSets.OCEAN_MONUMENTS, 0.4, 1024),
            new Expectation(BuiltinStructureSets.OCEAN_RUINS, 4.0, 1024),
            new Expectation(BuiltinStructureSets.BURIED_TREASURES, 2.0, 512))) {
            int inContinents = countPlacements(continents, spread(continentsSets, expectation.set()), expectation.radiusChunks());
            int inVanilla = countPlacements(vanilla, spread(vanillaSets, expectation.set()), expectation.radiusChunks());
            double ratio = (double) inContinents / inVanilla;
            String name = expectation.set().identifier().getPath();
            LOGGER.info(String.format(Locale.ROOT, "%s: %d placements in Continents, %d in Default (x%.2f, expected x%.1f)",
                name, inContinents, inVanilla, ratio, expectation.multiplier()));
            helper.assertTrue(between(ratio, expectation.multiplier() * 0.88, expectation.multiplier() * 1.12),
                String.format(Locale.ROOT, "%s x%.2f, expected x%.1f", name, ratio, expectation.multiplier()));
        }
        helper.succeed();
    }

    /** Treasure maps and /locate search at least 200 chunks for buried treasure in Continents worlds; other searches keep their radius. */
    @GameTest
    public void continentsSearchesFartherForBuriedTreasure(GameTestHelper helper) {
        HolderLookup.RegistryLookup<Structure> structures = registries(helper).lookupOrThrow(Registries.STRUCTURE);
        HolderSet<Structure> buriedTreasure = HolderSet.direct(structures.getOrThrow(BuiltinStructures.BURIED_TREASURE));
        HolderSet<Structure> villages = HolderSet.direct(structures.getOrThrow(BuiltinStructures.VILLAGE_PLAINS));
        ChunkGeneratorStructureState state = structureState(helper, world(helper, CONTINENTS, 1L));
        helper.assertValueEqual(ContinentsStructures.searchRadius(state, buriedTreasure, 50), 200, "buried treasure search radius");
        helper.assertValueEqual(ContinentsStructures.searchRadius(state, villages, 100), 100, "village search radius");
        ChunkGenerator testLevel = helper.getLevel().getChunkSource().getGenerator();
        helper.assertValueEqual(ContinentsStructures.searchRadius(testLevel, helper.getLevel(), buriedTreasure, 50), 50,
            "buried treasure search radius outside Continents");
        helper.succeed();
    }

    // -----------------------------------------------------------------------
    // Spawn
    // -----------------------------------------------------------------------

    /**
     * The world spawn is on land for every seed tried. Where vanilla's search
     * (2048 blocks around the origin) finds no spawn target, which with oceans
     * this wide means only sea, the wider search moves it farther out.
     */
    @GameTest
    public void worldSpawnIsOnLand(GameTestHelper helper) {
        List<String> widened = new ArrayList<>();
        for (long seed : SPAWN_SEEDS) {
            World world = world(helper, CONTINENTS, seed);
            List<SpawnTargetPoint> targets = spawnTargets(world);
            DensitySamplerSet samplers = samplers(world);
            BlockPos vanilla = NoiseSpawnFinder.findSpawnPosition(targets, samplers);
            ChunkPos origin = world.generator().getOrigin(world.randomState());
            int floor = floorHeight(world, origin.getMiddleBlockX(), origin.getMiddleBlockZ());
            helper.assertTrue(floor >= world.seaLevel(), String.format(Locale.ROOT,
                "seed %d: spawn chunk %d, %d is under water (floor y=%d)", seed, origin.x(), origin.z(), floor));
            if (isSpawnTarget(targets, samplers, vanilla)) {
                helper.assertTrue(origin.equals(ChunkPos.containing(vanilla)), "seed " + seed + ": a good vanilla spawn was replaced");
            } else {
                widened.add(seed + " (to " + origin.getMiddleBlockX() + ", " + origin.getMiddleBlockZ() + ")");
                helper.assertTrue(Math.max(Math.abs(origin.getMiddleBlockX()), Math.abs(origin.getMiddleBlockZ())) > 2048 / Math.sqrt(2),
                    "seed " + seed + ": the wider search returned a point inside vanilla's radius");
            }
        }
        LOGGER.info("World spawn on land for {} seeds; the wider search was needed for {}", SPAWN_SEEDS.length, widened);
        helper.assertTrue(widened.size() >= 2, "the wider search ran for only " + widened + ": pick seeds where vanilla's search finds only sea");
        helper.succeed();
    }

    /** The wider spawn search keeps a vanilla result that is a spawn target, and replaces one at sea with land beyond vanilla's radius. */
    @GameTest
    public void spawnSearchOnlyReplacesOceanSpawns(GameTestHelper helper) {
        World world = world(helper, CONTINENTS, 1L);
        List<SpawnTargetPoint> targets = spawnTargets(world);
        DensitySamplerSet samplers = samplers(world);
        int kept = 0;
        for (int x = -8192; x <= 8192 && kept < 20; x += 512) {
            for (int z = -8192; z <= 8192 && kept < 20; z += 512) {
                BlockPos pos = new BlockPos(x, 0, z);
                if (isSpawnTarget(targets, samplers, pos)) {
                    helper.assertTrue(SpawnSearch.findIfVanillaFailed(targets, samplers, pos).isEmpty(), "a good spawn at " + pos.toShortString() + " was replaced");
                    kept++;
                }
            }
        }
        helper.assertTrue(kept > 0, "no spawn target found to test with");

        // Pretend vanilla's search ended at sea: the survey sample farthest from land.
        BlockPos sea = farthestFromLand(survey(helper, CONTINENTS, 1L));
        helper.assertTrue(floorHeight(world, sea.getX(), sea.getZ()) < world.seaLevel(), "the survey's most open sea is not under water");
        BlockPos found = SpawnSearch.findIfVanillaFailed(targets, samplers, sea).orElse(null);
        helper.assertTrue(found != null, "no land found within 16384 blocks");
        int floor = floorHeight(world, found.getX(), found.getZ());
        LOGGER.info("Spawn search: {} good spawns kept; from sea at {} it found {} (floor y={})", kept, sea.toShortString(), found.toShortString(), floor);
        helper.assertTrue(isSpawnTarget(targets, samplers, found), "the replacement spawn is not a spawn target");
        helper.assertTrue(floor >= world.seaLevel(), "the replacement spawn " + found.toShortString() + " is under water");
        helper.assertTrue(Math.hypot(found.getX(), found.getZ()) > 2048, "the replacement spawn is inside vanilla's search radius");
        helper.succeed();
    }

    // -----------------------------------------------------------------------
    // Decoration
    // -----------------------------------------------------------------------

    /**
     * Extra kelp, coral and icebergs reach Continents generators only. Shared
     * biome lists are untouched, so feature indices (and with them every
     * feature's decoration seed) stay vanilla in other world types.
     */
    @GameTest
    public void oceanDecorationOnlyInContinents(GameTestHelper helper) {
        RegistryAccess registries = registries(helper);
        HolderLookup.RegistryLookup<PlacedFeature> placedFeatures = registries.lookupOrThrow(Registries.PLACED_FEATURE);
        HolderLookup.RegistryLookup<Biome> biomes = registries.lookupOrThrow(Registries.BIOME);
        Holder<PlacedFeature> kelp = placedFeatures.getOrThrow(placedFeature("dense_kelp"));
        Holder<PlacedFeature> coral = placedFeatures.getOrThrow(placedFeature("dense_coral"));
        Holder<PlacedFeature> icebergs = placedFeatures.getOrThrow(placedFeature("dense_icebergs"));
        List<Holder<PlacedFeature>> ours = List.of(kelp, coral, icebergs);

        NoiseBasedChunkGenerator continents = world(helper, CONTINENTS, 1L).generator();
        ContinentsDecoration.install(continents, placedFeatures);
        Function<Holder<Biome>, BiomeGenerationSettings> installed = continents.generationSettingsGetter;
        ContinentsDecoration.install(continents, placedFeatures);
        helper.assertTrue(continents.generationSettingsGetter == installed, "installing twice stacked the additions");

        assertHasFeature(helper, continents, biomes.getOrThrow(Biomes.OCEAN), GenerationStep.Decoration.VEGETAL_DECORATION, kelp);
        assertHasFeature(helper, continents, biomes.getOrThrow(Biomes.DEEP_LUKEWARM_OCEAN), GenerationStep.Decoration.VEGETAL_DECORATION, kelp);
        assertHasFeature(helper, continents, biomes.getOrThrow(Biomes.WARM_OCEAN), GenerationStep.Decoration.VEGETAL_DECORATION, coral);
        assertHasFeature(helper, continents, biomes.getOrThrow(Biomes.DEEP_FROZEN_OCEAN), GenerationStep.Decoration.LOCAL_MODIFICATIONS, icebergs);
        Holder<Biome> plains = biomes.getOrThrow(Biomes.PLAINS);
        helper.assertTrue(continents.getBiomeGenerationSettings(plains) == plains.value().getGenerationSettings(), "plains decoration changed");
        helper.assertTrue(stepFeatures(continents, GenerationStep.Decoration.VEGETAL_DECORATION).contains(kelp.value()),
            "the Continents feature order has no dense kelp");

        // The biomes themselves, and generators of other world types, never see the features.
        biomes.listElements().forEach(biome -> {
            for (Holder<PlacedFeature> feature : ours) {
                helper.assertTrue(!biome.value().getGenerationSettings().hasFeature(feature.value()),
                    biome.key().identifier() + " itself lists " + name(feature));
            }
        });
        NoiseBasedChunkGenerator vanilla = world(helper, DEFAULT, 1L).generator();
        for (FeatureSorter.StepFeatureData step : vanilla.featuresPerStep.get()) {
            for (Holder<PlacedFeature> feature : ours) {
                helper.assertTrue(!step.features().contains(feature.value()), "Default's feature order includes " + name(feature));
            }
        }
        helper.succeed();
    }

    /** The mod's placed features also refuse to place outside Continents worlds, as a second safeguard. */
    @GameTest
    public void continentsOnlyFilterBlocksOtherWorlds(GameTestHelper helper) {
        HolderLookup.RegistryLookup<PlacedFeature> placedFeatures = registries(helper).lookupOrThrow(Registries.PLACED_FEATURE);
        for (String path : List.of("dense_kelp", "dense_coral", "dense_icebergs")) {
            PlacedFeature feature = placedFeatures.getOrThrow(placedFeature(path)).value();
            helper.assertTrue(feature.placement().getFirst() == ContinentsOnlyFilter.INSTANCE, path + " does not start with the continents_only filter");
        }
        Predicate<ChunkGenerator> passes = generator -> {
            List<BlockPos> placed = new ArrayList<>();
            ContinentsOnlyFilter.INSTANCE.modify(new PlacementContext(helper.getLevel(), generator, Optional.empty()),
                RandomSource.create(0L), BlockPos.ZERO, placed::add);
            return !placed.isEmpty();
        };
        helper.assertTrue(passes.test(world(helper, CONTINENTS, 1L).generator()), "the filter blocks Continents worlds");
        helper.assertTrue(!passes.test(world(helper, DEFAULT, 1L).generator()), "the filter lets Default worlds through");
        helper.assertTrue(!passes.test(helper.getLevel().getChunkSource().getGenerator()), "the filter lets the flat test world through");
        helper.succeed();
    }

    // -----------------------------------------------------------------------
    // Worlds and surveys
    // -----------------------------------------------------------------------

    /** A fresh overworld generator of one world type, with the noise of one seed. */
    private record World(NoiseBasedChunkGenerator generator, RandomState randomState, LevelHeightAccessor heights, long seed) {
        int seaLevel() {
            return generator.getSeaLevel();
        }
    }

    private static World world(GameTestHelper helper, ResourceKey<WorldPreset> preset, long seed) {
        RegistryAccess registries = registries(helper);
        NoiseBasedChunkGenerator template = (NoiseBasedChunkGenerator) overworld(registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(preset).value());
        // A copy, so tests that change a generator (decoration) leave the registry's alone.
        NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(template.getBiomeSource(), template.generatorSettings());
        NoiseSettings noise = generator.generatorSettings().value().noiseSettings();
        LevelHeightAccessor heights = LevelHeightAccessor.create(noise.minY(), noise.height());
        RandomState randomState = RandomState.createForGenerator(registries.lookupOrThrow(Registries.NOISE), seed, generator, heights);
        return new World(generator, randomState, heights, seed);
    }

    private static ChunkGenerator overworld(WorldPreset preset) {
        return preset.overworld().orElseThrow().generator();
    }

    /**
     * A noise-only biome map, as /oceandepths map draws it: at each sample the
     * biome at the estimated surface, or at sea level where that is under water.
     */
    private record Survey(Holder<Biome>[] biomes, int[] surface, int size, int seaLevel) {
        int blockX(int index) {
            return -SURVEY_RADIUS + (index % size) * SURVEY_STEP;
        }

        int blockZ(int index) {
            return -SURVEY_RADIUS + (index / size) * SURVEY_STEP;
        }

        boolean isOcean(int index) {
            return biomes[index].is(BiomeTags.IS_OCEAN);
        }
    }

    /** Surveys are the slow part, so each is made once and shared by the tests (which all run on the server thread). */
    private static final Map<String, Survey> SURVEYS = new HashMap<>();

    private static Survey survey(GameTestHelper helper, ResourceKey<WorldPreset> preset, long seed) {
        return SURVEYS.computeIfAbsent(preset.identifier() + "/" + seed, key -> {
            long start = System.nanoTime();
            World world = world(helper, preset, seed);
            NoiseBiomeResolver resolver = world.generator().getBiomeSource().createUncachedResolver(world.randomState());
            DensityFunction surfaceLevel = world.generator().generatorSettings().value().noiseRouter().chunkSurfaceLevel();
            int size = 2 * SURVEY_RADIUS / SURVEY_STEP + 1;
            @SuppressWarnings("unchecked")
            Holder<Biome>[] biomes = (Holder<Biome>[]) new Holder[size * size];
            int[] surface = new int[size * size];
            int seaLevel = world.seaLevel();
            // The uncached resolver and sampler keep no per-thread state, so rows can be sampled in parallel.
            IntStream.range(0, size).parallel().forEach(row -> {
                for (int col = 0; col < size; col++) {
                    int x = -SURVEY_RADIUS + col * SURVEY_STEP;
                    int z = -SURVEY_RADIUS + row * SURVEY_STEP;
                    int y = (int) world.randomState().sampleBlockValueUncached(surfaceLevel, x, 0, z);
                    surface[row * size + col] = y;
                    biomes[row * size + col] = resolver.getNoiseBiome(x >> 2, Math.max(seaLevel, y) >> 2, z >> 2);
                }
            });
            LOGGER.info(String.format(Locale.ROOT, "Surveyed %s seed %d: %,d samples in %.1f s", preset.identifier(), seed, biomes.length,
                (System.nanoTime() - start) / 1.0e9));
            return new Survey(biomes, surface, size, seaLevel);
        });
    }

    private record Shares(double ocean, double nonColdOcean, double coldOcean, double deepOcean, double mushroom) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "ocean %.1f%% (non-cold %.1f%%, cold and frozen %.1f%%, deep %.1f%%), mushroom fields %.2f%%",
                100 * ocean, 100 * nonColdOcean, 100 * coldOcean, 100 * deepOcean, 100 * mushroom);
        }
    }

    /** Biome shares over all survey seeds. */
    private static Shares shares(GameTestHelper helper, ResourceKey<WorldPreset> preset) {
        long samples = 0;
        long ocean = 0;
        long cold = 0;
        long deep = 0;
        long mushroom = 0;
        for (long seed : SURVEY_SEEDS) {
            for (Holder<Biome> biome : survey(helper, preset, seed).biomes()) {
                samples++;
                if (biome.is(BiomeTags.IS_OCEAN)) {
                    ocean++;
                }
                if (biome.is(Biomes.COLD_OCEAN) || biome.is(Biomes.DEEP_COLD_OCEAN) || biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN)) {
                    cold++;
                }
                if (biome.is(Biomes.DEEP_OCEAN) || biome.is(Biomes.DEEP_LUKEWARM_OCEAN) || biome.is(Biomes.DEEP_COLD_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN)) {
                    deep++;
                }
                if (biome.is(Biomes.MUSHROOM_FIELDS)) {
                    mushroom++;
                }
            }
        }
        double total = samples;
        return new Shares(ocean / total, (ocean - cold) / total, cold / total, deep / total, mushroom / total);
    }

    /** Mean and largest distance, in blocks, from an ocean sample to the nearest non-ocean sample, over all survey seeds. */
    private static double[] distanceToLand(GameTestHelper helper, ResourceKey<WorldPreset> preset) {
        double sum = 0.0;
        double max = 0.0;
        long count = 0;
        for (long seed : SURVEY_SEEDS) {
            Survey survey = survey(helper, preset, seed);
            boolean[] land = new boolean[survey.biomes().length];
            for (int i = 0; i < land.length; i++) {
                land[i] = !survey.isOcean(i);
            }
            double[] squared = DistanceTransform.squaredDistances(land, survey.size());
            for (int i = 0; i < squared.length; i++) {
                if (!land[i]) {
                    double distance = Math.sqrt(squared[i]) * SURVEY_STEP;
                    sum += distance;
                    max = Math.max(max, distance);
                    count++;
                }
            }
        }
        return new double[] {sum / count, max};
    }

    /** Of the ocean-biome survey samples (every 7th), the share whose real terrain is at or above sea level. */
    private static double dryOceanShare(GameTestHelper helper, ResourceKey<WorldPreset> preset) {
        AtomicInteger ocean = new AtomicInteger();
        AtomicInteger dry = new AtomicInteger();
        for (long seed : SURVEY_SEEDS) {
            World world = world(helper, preset, seed);
            Survey survey = survey(helper, preset, seed);
            IntStream.range(0, survey.biomes().length / 7).parallel().map(i -> i * 7).filter(survey::isOcean).forEach(i -> {
                ocean.incrementAndGet();
                if (floorHeight(world, survey.blockX(i), survey.blockZ(i)) >= world.seaLevel()) {
                    dry.incrementAndGet();
                }
            });
        }
        return (double) dry.get() / ocean.get();
    }

    /**
     * Overhanging columns among survey samples whose estimated surface is within a few blocks of sea level, and a
     * check of the shape reconstruction on every 25th: {overhanging, checked, solid blocks the shape missed, solid blocks compared}.
     */
    private static int[] overhangingCoastColumns(GameTestHelper helper, ResourceKey<WorldPreset> preset) {
        DensityFunction terrain = terrainShape(helper, preset);
        AtomicInteger checked = new AtomicInteger();
        AtomicInteger overhanging = new AtomicInteger();
        AtomicInteger solidBlocks = new AtomicInteger();
        AtomicInteger mismatches = new AtomicInteger();
        for (long seed : SURVEY_SEEDS) {
            World world = world(helper, preset, seed);
            Survey survey = survey(helper, preset, seed);
            int seaLevel = world.seaLevel();
            IntStream.range(0, survey.biomes().length).parallel()
                .filter(i -> survey.surface()[i] >= seaLevel - 2 && survey.surface()[i] <= seaLevel + 4)
                .forEach(i -> {
                    int x = survey.blockX(i);
                    int z = survey.blockZ(i);
                    TerrainColumn column = terrainColumn(world, terrain, x, z);
                    if (checked.incrementAndGet() % 25 == 0) {
                        int[] mismatch = shapeMismatches(world, column, x, z);
                        mismatches.addAndGet(mismatch[0]);
                        solidBlocks.addAndGet(mismatch[1]);
                    }
                    if (overhangs(world, column)) {
                        overhanging.incrementAndGet();
                    }
                });
        }
        return new int[] {overhanging.get(), checked.get(), mismatches.get(), solidBlocks.get()};
    }

    /**
     * The terrain before caves: the noise settings' sloped_cheese density
     * function (positive is solid), which final_density upscales and then
     * carves caves into.
     */
    private static DensityFunction terrainShape(GameTestHelper helper, ResourceKey<WorldPreset> preset) {
        Identifier id = preset == CONTINENTS
            ? Identifier.fromNamespaceAndPath("oceandepths", "continents/sloped_cheese")
            : Identifier.withDefaultNamespace("overworld/sloped_cheese");
        return registries(helper).lookupOrThrow(Registries.DENSITY_FUNCTION)
            .getOrThrow(ResourceKey.create(Registries.DENSITY_FUNCTION, id)).value();
    }

    /**
     * One column of the terrain shape as the generator builds it: final_density
     * samples sloped_cheese at the corners of 4 x 8 x 4 block cells and
     * interpolates linearly between them (its "upscale" step). Sampling every
     * block instead would show noise detail the real terrain never has.
     */
    private static final class TerrainColumn {
        private static final int CELL_WIDTH = 4;
        private static final int CELL_HEIGHT = 8;

        private final int bottom;
        private final double[] corners;

        TerrainColumn(World world, DensityFunction terrain, int x, int z, int minY, int maxY) {
            int x0 = Math.floorDiv(x, CELL_WIDTH) * CELL_WIDTH;
            int z0 = Math.floorDiv(z, CELL_WIDTH) * CELL_WIDTH;
            double fx = (x - x0) / (double) CELL_WIDTH;
            double fz = (z - z0) / (double) CELL_WIDTH;
            bottom = Math.floorDiv(minY, CELL_HEIGHT) * CELL_HEIGHT;
            corners = new double[Math.floorDiv(maxY - bottom, CELL_HEIGHT) + 2];
            for (int i = 0; i < corners.length; i++) {
                int y = bottom + i * CELL_HEIGHT;
                double north = lerp(fx, sample(world, terrain, x0, y, z0), sample(world, terrain, x0 + CELL_WIDTH, y, z0));
                double south = lerp(fx, sample(world, terrain, x0, y, z0 + CELL_WIDTH), sample(world, terrain, x0 + CELL_WIDTH, y, z0 + CELL_WIDTH));
                corners[i] = lerp(fz, north, south);
            }
        }

        boolean isSolid(int y) {
            int cell = Math.floorDiv(y - bottom, CELL_HEIGHT);
            double fy = (y - bottom - cell * CELL_HEIGHT) / (double) CELL_HEIGHT;
            return lerp(fy, corners[cell], corners[cell + 1]) > 0.0;
        }

        private static double sample(World world, DensityFunction terrain, int x, int y, int z) {
            return world.randomState().sampleBlockValueUncached(terrain, x, y, z);
        }

        private static double lerp(double t, double from, double to) {
            return from + t * (to - from);
        }
    }

    /** The lowest and highest y the overhang check looks at, relative to sea level. */
    private static final int OVERHANG_DEPTH = 8;
    private static final int OVERHANG_HEIGHT = 40;

    private static TerrainColumn terrainColumn(World world, DensityFunction terrain, int x, int z) {
        return new TerrainColumn(world, terrain, x, z, world.seaLevel() - OVERHANG_DEPTH, world.seaLevel() + OVERHANG_HEIGHT);
    }

    /**
     * True if the terrain has solid ground at or above sea level with open
     * space under it, down to 8 blocks below sea level: once flooded, land
     * standing over the sea instead of on the sea floor.
     */
    private static boolean overhangs(World world, TerrainColumn column) {
        int seaLevel = world.seaLevel();
        boolean solidAbove = false;
        for (int y = seaLevel + OVERHANG_HEIGHT; y >= seaLevel - OVERHANG_DEPTH; y--) {
            if (column.isSolid(y)) {
                solidAbove |= y >= seaLevel;
            } else if (solidAbove) {
                return true;
            }
        }
        return false;
    }

    /**
     * Blocks the generator makes solid that the reconstructed shape calls
     * empty, out of the solid blocks checked. Caves only remove blocks, so this
     * should be zero; it checks the reconstruction itself.
     */
    private static int[] shapeMismatches(World world, TerrainColumn column, int x, int z) {
        var blocks = world.generator().getBaseColumn(x, z, world.heights(), world.randomState());
        int solid = 0;
        int mismatched = 0;
        for (int y = world.seaLevel() - OVERHANG_DEPTH; y <= world.seaLevel() + OVERHANG_HEIGHT; y++) {
            if (blocks.isSolid(y)) {
                solid++;
                if (!column.isSolid(y)) {
                    mismatched++;
                }
            }
        }
        return new int[] {mismatched, solid};
    }

    /**
     * Land samples with at least 85% ocean within 8 samples (about 1000 blocks)
     * around them, at most {@code limit}, spread at least 16 samples apart.
     * Returns block x, z pairs.
     */
    private static List<int[]> openOceanIslands(Survey survey, int limit) {
        int size = survey.size();
        int[] oceanSums = new int[(size + 1) * (size + 1)];
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                oceanSums[(z + 1) * (size + 1) + x + 1] = (survey.isOcean(z * size + x) ? 1 : 0)
                    + oceanSums[z * (size + 1) + x + 1] + oceanSums[(z + 1) * (size + 1) + x] - oceanSums[z * (size + 1) + x];
            }
        }
        int window = 8;
        List<int[]> islands = new ArrayList<>();
        List<int[]> cells = new ArrayList<>();
        for (int z = window; z < size - window && islands.size() < limit; z++) {
            for (int x = window; x < size - window && islands.size() < limit; x++) {
                int i = z * size + x;
                if (survey.isOcean(i) || survey.surface()[i] < survey.seaLevel()) {
                    continue;
                }
                int x0 = x - window, z0 = z - window, x1 = x + window + 1, z1 = z + window + 1;
                int oceanCount = oceanSums[z1 * (size + 1) + x1] - oceanSums[z0 * (size + 1) + x1] - oceanSums[z1 * (size + 1) + x0] + oceanSums[z0 * (size + 1) + x0];
                int windowCells = (2 * window + 1) * (2 * window + 1);
                final int cellX = x, cellZ = z;
                if (oceanCount >= 0.85 * windowCells && cells.stream().noneMatch(c -> Math.max(Math.abs(c[0] - cellX), Math.abs(c[1] - cellZ)) < 16)) {
                    cells.add(new int[] {x, z});
                    islands.add(new int[] {survey.blockX(i), survey.blockZ(i)});
                }
            }
        }
        return islands;
    }

    /** The ocean sample of a survey farthest from any non-ocean sample, as a block position. */
    private static BlockPos farthestFromLand(Survey survey) {
        boolean[] land = new boolean[survey.biomes().length];
        for (int i = 0; i < land.length; i++) {
            land[i] = !survey.isOcean(i);
        }
        double[] squared = DistanceTransform.squaredDistances(land, survey.size());
        int farthest = 0;
        for (int i = 1; i < squared.length; i++) {
            if (squared[i] > squared[farthest]) {
                farthest = i;
            }
        }
        return new BlockPos(survey.blockX(farthest), 0, survey.blockZ(farthest));
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private static RegistryAccess registries(GameTestHelper helper) {
        return helper.getLevel().registryAccess();
    }

    /** Height of the first block above the highest solid block: below sea level means the column is under water. */
    private static int floorHeight(World world, int x, int z) {
        return world.generator().getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, world.heights(), world.randomState());
    }

    private static List<SpawnTargetPoint> spawnTargets(World world) {
        return world.generator().generatorSettings().value().spawnTarget();
    }

    /** Whether a position lies inside every range of one of the noise settings' spawn targets, as SpawnSearch tests it. */
    private static boolean isSpawnTarget(List<SpawnTargetPoint> targets, DensitySamplerSet samplers, BlockPos pos) {
        int x = QuartPos.toBlock(QuartPos.fromBlock(pos.getX()));
        int z = QuartPos.toBlock(QuartPos.fromBlock(pos.getZ()));
        return targets.stream().anyMatch(target -> target.sampleFitness(samplers, x, 0, z) == 0L);
    }

    private static DensitySamplerSet samplers(World world) {
        return world.randomState().samplersWithContext(SamplerContext.builder().enableCaches().build());
    }

    private static ChunkGeneratorStructureState structureState(GameTestHelper helper, World world) {
        return world.generator().createState(registries(helper).lookupOrThrow(Registries.STRUCTURE_SET), world.randomState(), world.seed());
    }

    /**
     * The state's structure sets by registry key. Rescaled copies have no key
     * of their own, but they share the original set's structure list.
     */
    private static Map<ResourceKey<StructureSet>, Holder<StructureSet>> byKey(HolderLookup.RegistryLookup<StructureSet> registry,
                                                                               ChunkGeneratorStructureState state) {
        Map<List<StructureSet.StructureSelectionEntry>, ResourceKey<StructureSet>> keys = new IdentityHashMap<>();
        registry.listElements().forEach(set -> keys.put(set.value().structures(), set.key()));
        Map<ResourceKey<StructureSet>, Holder<StructureSet>> result = new HashMap<>();
        for (Holder<StructureSet> set : state.possibleStructureSets()) {
            ResourceKey<StructureSet> key = keys.get(set.value().structures());
            if (key == null) {
                throw new IllegalStateException("structure set with an unknown structure list: " + set);
            }
            result.put(key, set);
        }
        return result;
    }

    private static RandomSpreadStructurePlacement spread(Map<ResourceKey<StructureSet>, Holder<StructureSet>> sets, ResourceKey<StructureSet> key) {
        Holder<StructureSet> set = sets.get(key);
        if (set == null) {
            throw new IllegalStateException(key.identifier() + " is not in the overworld");
        }
        return (RandomSpreadStructurePlacement) set.value().placement();
    }

    private static void assertGrid(GameTestHelper helper, Map<ResourceKey<StructureSet>, Holder<StructureSet>> sets,
                                   ResourceKey<StructureSet> key, int spacing, int separation) {
        RandomSpreadStructurePlacement placement = spread(sets, key);
        helper.assertValueEqual(placement.spacing(), spacing, key.identifier().getPath() + " spacing");
        helper.assertValueEqual(placement.separation(), separation, key.identifier().getPath() + " separation");
    }

    /**
     * Structure chunks of a placement in a square of chunks around the origin,
     * after its frequency and exclusion zone (biomes and terrain not checked).
     */
    private static int countPlacements(ChunkGeneratorStructureState state, StructurePlacement placement, int radiusChunks) {
        RandomSpreadStructurePlacement spread = (RandomSpreadStructurePlacement) placement;
        int spacing = spread.spacing();
        int count = 0;
        for (int gridX = Math.floorDiv(-radiusChunks, spacing); gridX <= Math.floorDiv(radiusChunks - 1, spacing); gridX++) {
            for (int gridZ = Math.floorDiv(-radiusChunks, spacing); gridZ <= Math.floorDiv(radiusChunks - 1, spacing); gridZ++) {
                ChunkPos chunk = spread.getPotentialStructureChunk(state.getLevelSeed(), gridX * spacing, gridZ * spacing);
                if (chunk.x() >= -radiusChunks && chunk.x() < radiusChunks && chunk.z() >= -radiusChunks && chunk.z() < radiusChunks
                    && spread.isStructureChunk(state, chunk.x(), chunk.z())) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void assertHasFeature(GameTestHelper helper, ChunkGenerator generator, Holder<Biome> biome,
                                         GenerationStep.Decoration step, Holder<PlacedFeature> feature) {
        List<HolderSet<PlacedFeature>> features = generator.getBiomeGenerationSettings(biome).features();
        helper.assertTrue(features.size() > step.ordinal() && features.get(step.ordinal()).contains(feature),
            name(biome) + " has no " + name(feature) + " in " + step.name());
    }

    private static List<PlacedFeature> stepFeatures(ChunkGenerator generator, GenerationStep.Decoration step) {
        return generator.featuresPerStep.get().get(step.ordinal()).features();
    }

    private static ResourceKey<PlacedFeature> placedFeature(String path) {
        return ResourceKey.create(Registries.PLACED_FEATURE, Identifier.fromNamespaceAndPath("oceandepths", path));
    }

    /** A temperature in the middle of the vanilla band that matches t's band under the Continents ocean thresholds. */
    private static float vanillaOceanTemperature(float t) {
        if (t < -0.56F) {
            return -0.7F; // frozen
        } else if (t < -0.315F) {
            return -0.3F; // cold
        } else if (t < 0.2F) {
            return 0.0F; // temperate
        }
        return t; // lukewarm and warm bands are unchanged
    }

    private static boolean sameBiome(Holder<Biome> a, Holder<Biome> b) {
        return a.unwrapKey().equals(b.unwrapKey());
    }

    private static boolean near(float value, float[] edges) {
        for (float edge : edges) {
            if (Math.abs(value - edge) < 0.01F) {
                return true;
            }
        }
        return false;
    }

    private static boolean between(double value, double min, double max) {
        return value >= min && value <= max;
    }

    private static String percent(double share) {
        return String.format(Locale.ROOT, "%.1f%%", 100 * share);
    }

    private static String name(Holder<?> holder) {
        return holder.unwrapKey().map(key -> key.identifier().toString()).orElse(holder.toString());
    }
}
