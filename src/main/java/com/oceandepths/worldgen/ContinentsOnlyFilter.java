package com.oceandepths.worldgen;

import com.mojang.serialization.MapCodec;
import com.oceandepths.OceanDepths;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;

/**
 * Placement filter {@code {"type": "oceandepths:continents_only"}}.
 *
 * Biome feature lists are shared by every world type, so features added to
 * vanilla ocean biomes would otherwise also appear in Default worlds. This
 * filter lets them place only in a Continents overworld.
 */
public final class ContinentsOnlyFilter implements PlacementFilter {

    public static final ContinentsOnlyFilter INSTANCE = new ContinentsOnlyFilter();
    public static final MapCodec<ContinentsOnlyFilter> CODEC = MapCodec.unit(() -> INSTANCE);

    private ContinentsOnlyFilter() {
    }

    public static void register() {
        Registry.register(BuiltInRegistries.PLACEMENT_MODIFIER_TYPE,
            Identifier.fromNamespaceAndPath(OceanDepths.MOD_ID, "continents_only"), CODEC);
    }

    @Override
    public boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos origin) {
        return ContinentsWorldType.isContinents(context.generator());
    }

    @Override
    public MapCodec<ContinentsOnlyFilter> codec() {
        return CODEC;
    }
}
