package com.oceandepths.command;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

import java.util.Locale;

/** Counts ocean biome samples and reports their shares. */
final class OceanTally {
    long samples;
    long nonColdOcean;
    long coldOcean;
    long frozenOcean;
    long deepOcean;
    long mushroom;

    void add(Holder<Biome> biome) {
        samples++;
        if (biome.is(Biomes.DEEP_OCEAN) || biome.is(Biomes.DEEP_LUKEWARM_OCEAN)
            || biome.is(Biomes.DEEP_COLD_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN)) deepOcean++;
        if (biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN)) frozenOcean++;
        else if (biome.is(Biomes.COLD_OCEAN) || biome.is(Biomes.DEEP_COLD_OCEAN)) coldOcean++;
        else if (biome.is(BiomeTags.IS_OCEAN)) nonColdOcean++;
        else if (biome.is(Biomes.MUSHROOM_FIELDS)) mushroom++;
    }

    String summary() {
        return String.format(Locale.ROOT, "Ocean biomes %.1f%% (non-cold %.1f%%, cold %.1f%%, frozen %.1f%%; deep %.1f%%), mushroom fields %.2f%%.",
            percentage(nonColdOcean + coldOcean + frozenOcean, samples),
            percentage(nonColdOcean, samples), percentage(coldOcean, samples),
            percentage(frozenOcean, samples), percentage(deepOcean, samples), percentage(mushroom, samples));
    }

    static double percentage(long value, long total) {
        return total == 0 ? 0.0 : 100.0 * value / total;
    }
}
