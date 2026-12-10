package com.oceandepths;

import com.oceandepths.command.OceanDepthsCommand;
import com.oceandepths.command.ScanCommand;
import com.oceandepths.worldgen.ContinentsBiomeSource;
import com.oceandepths.worldgen.ContinentsOnlyFilter;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ocean Depths adds the "Continents" world type (see ContinentsWorldType).
 * Nothing here changes Default or other vanilla world types.
 */
public class OceanDepths implements ModInitializer {

    public static final String MOD_ID = "oceandepths";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        ContinentsBiomeSource.register();
        ContinentsOnlyFilter.register();
        registerOceanDecorations();
        CommandRegistrationCallback.EVENT.register(
            (dispatcher, registryAccess, environment) -> {
                ScanCommand.register(dispatcher);
                OceanDepthsCommand.register(dispatcher);
            }
        );
    }

    /**
     * Extra ocean decoration for the much larger oceans. Biome feature lists
     * are shared between world types, so each placed feature starts with the
     * oceandepths:continents_only filter and only places in Continents worlds.
     */
    private void registerOceanDecorations() {
        BiomeModifications.addFeature(
            BiomeSelectors.includeByKey(
                Biomes.OCEAN, Biomes.DEEP_OCEAN,
                Biomes.LUKEWARM_OCEAN, Biomes.DEEP_LUKEWARM_OCEAN
            ),
            GenerationStep.Decoration.VEGETAL_DECORATION,
            placedFeature("dense_kelp")
        );
        BiomeModifications.addFeature(
            BiomeSelectors.includeByKey(Biomes.WARM_OCEAN),
            GenerationStep.Decoration.VEGETAL_DECORATION,
            placedFeature("dense_coral")
        );
        BiomeModifications.addFeature(
            BiomeSelectors.includeByKey(Biomes.FROZEN_OCEAN, Biomes.DEEP_FROZEN_OCEAN),
            GenerationStep.Decoration.LOCAL_MODIFICATIONS,
            placedFeature("dense_icebergs")
        );
    }

    private static ResourceKey<PlacedFeature> placedFeature(String path) {
        return ResourceKey.create(Registries.PLACED_FEATURE, Identifier.fromNamespaceAndPath(MOD_ID, path));
    }
}
