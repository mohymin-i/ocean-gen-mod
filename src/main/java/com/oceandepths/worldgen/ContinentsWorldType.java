package com.oceandepths.worldgen;

import com.oceandepths.OceanDepths;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPreset;

/**
 * The "Continents" world type: pre-1.7 style overworld generation with
 * continents separated by oceans thousands of blocks wide.
 *
 * Everything the mod changes is keyed off this world type. The preset is
 * data-driven:
 *   - world_preset/continents.json           the entry shown under World Type
 *   - noise_settings/continents.json         vanilla overworld settings, rewired
 *                                            to the continent-scale terrain below
 *   - density_function/continents/*.json     the new continentalness field and
 *                                            the terrain splines that read it
 *   - multi_noise_biome_source_parameter_list/continents.json
 *                                            biome layout (see ContinentsBiomeSource)
 *
 * Default and other vanilla world types never reference any of these, so
 * they generate exactly as in vanilla.
 */
public final class ContinentsWorldType {

    public static final Identifier ID = Identifier.fromNamespaceAndPath(OceanDepths.MOD_ID, "continents");

    public static final ResourceKey<WorldPreset> WORLD_PRESET = ResourceKey.create(Registries.WORLD_PRESET, ID);
    public static final ResourceKey<NoiseGeneratorSettings> NOISE_SETTINGS = ResourceKey.create(Registries.NOISE_SETTINGS, ID);

    private ContinentsWorldType() {
    }

    /** True if the generator is a Continents overworld generator. */
    public static boolean isContinents(ChunkGenerator generator) {
        return generator instanceof NoiseBasedChunkGenerator noise && noise.stable(NOISE_SETTINGS);
    }
}
