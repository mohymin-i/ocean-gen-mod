package com.oceandepths.worldgen;

import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList.Preset;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Biome layout for the Continents world type.
 *
 * Starts from the vanilla overworld biome parameters (so land biomes, caves
 * and any biomes other mods inject into the vanilla builder are preserved) and
 * changes only the temperature bands of the ocean biomes.
 *
 * Continents worlds have roughly 48% ocean surface instead of vanilla's ~29%.
 * With vanilla temperature bands, cold and frozen oceans would grow by the
 * same factor. The project goal is that only non-cold oceans become twice as
 * common while cold and frozen oceans keep their vanilla share of the world,
 * so their temperature bands are narrowed by the ratio of vanilla to Continents
 * ocean area (~0.6) and the freed range goes to temperate ocean.
 *
 * Thresholds are temperature-noise quantiles measured over 10 seeds:
 *   vanilla:    frozen T < -0.45 (12.3% of the world), cold T < -0.15 (34.9%)
 *   continents: frozen T < -0.56 ( 7.3%),              cold T < -0.315 (20.8%)
 */
public final class ContinentsBiomeSource {

    public static final Identifier ID = ContinentsWorldType.ID;

    private static final Climate.Parameter VANILLA_FROZEN = Climate.Parameter.span(-1.0F, -0.45F);
    private static final Climate.Parameter VANILLA_COLD = Climate.Parameter.span(-0.45F, -0.15F);
    private static final Climate.Parameter VANILLA_TEMPERATE = Climate.Parameter.span(-0.15F, 0.2F);

    private static final float FROZEN_OCEAN_MAX_TEMPERATURE = -0.56F;
    private static final float COLD_OCEAN_MAX_TEMPERATURE = -0.315F;

    private static final Climate.Parameter OCEAN_FROZEN = Climate.Parameter.span(-1.0F, FROZEN_OCEAN_MAX_TEMPERATURE);
    private static final Climate.Parameter OCEAN_COLD = Climate.Parameter.span(FROZEN_OCEAN_MAX_TEMPERATURE, COLD_OCEAN_MAX_TEMPERATURE);
    private static final Climate.Parameter OCEAN_TEMPERATE = Climate.Parameter.span(COLD_OCEAN_MAX_TEMPERATURE, 0.2F);

    private static final Set<ResourceKey<Biome>> REBANDED_OCEANS = Set.of(
        Biomes.FROZEN_OCEAN, Biomes.DEEP_FROZEN_OCEAN,
        Biomes.COLD_OCEAN, Biomes.DEEP_COLD_OCEAN,
        Biomes.OCEAN, Biomes.DEEP_OCEAN
    );

    public static final Preset PRESET = new Preset(ID, new Preset.SourceProvider() {
        @Override
        public <T> Climate.ParameterList<T> apply(Function<ResourceKey<Biome>, T> function) {
            return build(function);
        }
    });

    private ContinentsBiomeSource() {
    }

    /**
     * Makes {@code "preset": "oceandepths:continents"} resolvable in
     * multi_noise_biome_source_parameter_list files. Must run before data
     * packs are loaded (mod initialization is early enough).
     */
    public static void register() {
        Map<Identifier, Preset> presets = new HashMap<>(Preset.BY_NAME);
        presets.put(ID, PRESET);
        Preset.BY_NAME = presets;
    }

    static <T> Climate.ParameterList<T> build(Function<ResourceKey<Biome>, T> function) {
        Climate.ParameterList<ResourceKey<Biome>> vanilla = MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD.provider().apply(key -> key);
        List<Pair<Climate.ParameterPoint, T>> entries = new ArrayList<>(vanilla.values().size());
        for (Pair<Climate.ParameterPoint, ResourceKey<Biome>> entry : vanilla.values()) {
            Climate.ParameterPoint point = entry.getFirst();
            if (REBANDED_OCEANS.contains(entry.getSecond())) {
                point = rebandOceanTemperature(point);
            }
            entries.add(Pair.of(point, function.apply(entry.getSecond())));
        }
        return new Climate.ParameterList<>(entries);
    }

    private static Climate.ParameterPoint rebandOceanTemperature(Climate.ParameterPoint point) {
        Climate.Parameter temperature = point.temperature();
        if (temperature.equals(VANILLA_FROZEN)) {
            temperature = OCEAN_FROZEN;
        } else if (temperature.equals(VANILLA_COLD)) {
            temperature = OCEAN_COLD;
        } else if (temperature.equals(VANILLA_TEMPERATE)) {
            temperature = OCEAN_TEMPERATE;
        } else {
            return point;
        }
        return new Climate.ParameterPoint(temperature, point.humidity(), point.continentalness(),
            point.erosion(), point.depth(), point.weirdness(), point.offset());
    }
}
