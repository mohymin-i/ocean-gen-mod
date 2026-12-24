package com.oceandepths.worldgen;

import com.google.common.base.Suppliers;
import com.oceandepths.OceanDepths;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Extra ocean decoration (denser kelp, coral and icebergs) for Continents
 * worlds only.
 *
 * Biome feature lists are shared by every world type, and each feature's
 * decoration seed is its index in the generator's global feature order. Adding
 * a feature to a vanilla biome (for example with Fabric's
 * BiomeModifications.addFeature) shifts the seeds of unrelated features, so ores,
 * trees and stone blobs land in different places even in Default worlds.
 *
 * Instead, when the server starts, each Continents generator gets its own view
 * of the biome generation settings with the extra features appended, and its own
 * feature order built from that view. The biomes themselves, and every other
 * generator, are left untouched.
 */
public final class ContinentsDecoration {

    private record Addition(GenerationStep.Decoration step, ResourceKey<PlacedFeature> feature, Set<ResourceKey<Biome>> biomes) {
    }

    private static final List<Addition> ADDITIONS = List.of(
        new Addition(GenerationStep.Decoration.VEGETAL_DECORATION, placedFeature("dense_kelp"),
            Set.of(Biomes.OCEAN, Biomes.DEEP_OCEAN, Biomes.LUKEWARM_OCEAN, Biomes.DEEP_LUKEWARM_OCEAN)),
        new Addition(GenerationStep.Decoration.VEGETAL_DECORATION, placedFeature("dense_coral"),
            Set.of(Biomes.WARM_OCEAN)),
        new Addition(GenerationStep.Decoration.LOCAL_MODIFICATIONS, placedFeature("dense_icebergs"),
            Set.of(Biomes.FROZEN_OCEAN, Biomes.DEEP_FROZEN_OCEAN))
    );

    private ContinentsDecoration() {
    }

    public static void register() {
        // Runs after the server's registries (and Fabric's biome modifications) are
        // final, and before any level is created or any chunk is generated.
        ServerLifecycleEvents.SERVER_STARTING.register(server -> install(server.registryAccess()));
    }

    private static void install(RegistryAccess registries) {
        HolderGetter<PlacedFeature> placedFeatures = registries.lookupOrThrow(Registries.PLACED_FEATURE);
        registries.lookupOrThrow(Registries.LEVEL_STEM).stream()
            .map(LevelStem::generator)
            .filter(ContinentsWorldType::isContinents)
            .forEach(generator -> install(generator, placedFeatures));
    }

    /**
     * Gives a Continents generator its own generation settings with the extra
     * features, and a feature order built from them. Safe to call more than
     * once. Public so the in-game tests can install it on generators they
     * build themselves.
     */
    public static void install(ChunkGenerator generator, HolderGetter<PlacedFeature> placedFeatures) {
        if (generator.generationSettingsGetter instanceof ExtendedSettings) {
            return;
        }
        Function<Holder<Biome>, BiomeGenerationSettings> base = generator.generationSettingsGetter;
        Map<Biome, BiomeGenerationSettings> extended = new IdentityHashMap<>();
        for (Holder<Biome> biome : generator.getBiomeSource().possibleBiomes()) {
            Map<GenerationStep.Decoration, List<Holder<PlacedFeature>>> additions = additionsFor(biome, placedFeatures);
            if (additions != null) {
                extended.put(biome.value(), extend(base.apply(biome), additions));
            }
        }

        OceanDepths.LOGGER.info("Continents ocean decoration added to {} biomes", extended.size());
        generator.generationSettingsGetter = new ExtendedSettings(base, extended);
        generator.featuresPerStep = Suppliers.memoize(() -> FeatureSorter.buildFeaturesPerStep(
            List.copyOf(generator.getBiomeSource().possibleBiomes()),
            biome -> generator.getBiomeGenerationSettings(biome).features(),
            true));
    }

    /** The extra placed features for a biome by generation step, or null if there are none. */
    private static Map<GenerationStep.Decoration, List<Holder<PlacedFeature>>> additionsFor(Holder<Biome> biome,
                                                                                           HolderGetter<PlacedFeature> placedFeatures) {
        Optional<ResourceKey<Biome>> key = biome.unwrapKey();
        if (key.isEmpty()) {
            return null;
        }
        Map<GenerationStep.Decoration, List<Holder<PlacedFeature>>> perStep = null;
        for (Addition addition : ADDITIONS) {
            if (!addition.biomes().contains(key.get())) {
                continue;
            }
            Optional<? extends Holder<PlacedFeature>> feature = placedFeatures.get(addition.feature());
            if (feature.isEmpty()) {
                OceanDepths.LOGGER.warn("Placed feature {} is missing; Continents worlds will generate without it", addition.feature().identifier());
                continue;
            }
            if (perStep == null) {
                perStep = new EnumMap<>(GenerationStep.Decoration.class);
            }
            perStep.computeIfAbsent(addition.step(), step -> new ArrayList<>()).add(feature.get());
        }
        return perStep;
    }

    private static BiomeGenerationSettings extend(BiomeGenerationSettings base,
                                                  Map<GenerationStep.Decoration, List<Holder<PlacedFeature>>> additions) {
        BiomeGenerationSettings.PlainBuilder builder = new BiomeGenerationSettings.PlainBuilder();
        for (Holder<WorldCarver> carver : base.getCarvers()) {
            builder.addCarver(carver);
        }
        List<HolderSet<PlacedFeature>> features = base.features();
        GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
        for (int step = 0; step < Math.max(features.size(), steps.length); step++) {
            if (step < features.size()) {
                for (Holder<PlacedFeature> feature : features.get(step)) {
                    builder.addFeature(step, feature);
                }
            }
            if (step < steps.length) {
                for (Holder<PlacedFeature> feature : additions.getOrDefault(steps[step], List.of())) {
                    builder.addFeature(step, feature);
                }
            }
        }
        return builder.build();
    }

    private static ResourceKey<PlacedFeature> placedFeature(String path) {
        return ResourceKey.create(Registries.PLACED_FEATURE, Identifier.fromNamespaceAndPath(OceanDepths.MOD_ID, path));
    }

    /** Generation settings as seen by a Continents generator: vanilla's, plus the additions above. */
    private record ExtendedSettings(Function<Holder<Biome>, BiomeGenerationSettings> base,
                                    Map<Biome, BiomeGenerationSettings> extended)
        implements Function<Holder<Biome>, BiomeGenerationSettings> {

        @Override
        public BiomeGenerationSettings apply(Holder<Biome> biome) {
            BiomeGenerationSettings settings = extended.get(biome.value());
            return settings != null ? settings : base.apply(biome);
        }
    }
}
