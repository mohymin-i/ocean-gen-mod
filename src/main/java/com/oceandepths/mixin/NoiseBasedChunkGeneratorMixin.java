package com.oceandepths.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.oceandepths.worldgen.ContinentsWorldType;
import com.oceandepths.worldgen.SpawnSearch;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.SpawnTargetPoint;
import net.minecraft.world.level.levelgen.densityfunction.DensitySamplerSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * In Continents worlds, falls back to a wider land search when vanilla's
 * 2048-block spawn search ends up in open ocean (see SpawnSearch). The world
 * origin found here is both the initial spawn and the structure state's
 * dimension origin. Other world types keep vanilla's result.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin {

    @WrapOperation(
        method = "getOrigin",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseSpawnFinder;findSpawnPosition(Ljava/util/List;Lnet/minecraft/world/level/levelgen/densityfunction/DensitySamplerSet;)Lnet/minecraft/core/BlockPos;")
    )
    private BlockPos oceandepths$searchFurtherForLand(List<SpawnTargetPoint> targets, DensitySamplerSet samplers, Operation<BlockPos> original) {
        BlockPos vanilla = original.call(targets, samplers);
        if (!ContinentsWorldType.isContinents((NoiseBasedChunkGenerator) (Object) this)) {
            return vanilla;
        }
        return SpawnSearch.findIfVanillaFailed(targets, samplers, vanilla).orElse(vanilla);
    }
}
