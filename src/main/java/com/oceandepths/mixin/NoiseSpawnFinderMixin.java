package com.oceandepths.mixin;

import com.oceandepths.worldgen.SpawnSearch;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.NoiseSpawnFinder;
import net.minecraft.world.level.levelgen.SpawnTargetPoint;
import net.minecraft.world.level.levelgen.densityfunction.DensitySamplerSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Falls back to a wider land search when vanilla's 2048-block spawn search
 * ends up in open ocean (see SpawnSearch).
 */
@Mixin(NoiseSpawnFinder.class)
public abstract class NoiseSpawnFinderMixin {
    @Inject(method = "findSpawnPosition", at = @At("RETURN"), cancellable = true)
    private static void oceandepths$searchFurtherForLand(List<SpawnTargetPoint> targets, DensitySamplerSet samplers,
                                                         CallbackInfoReturnable<BlockPos> cir) {
        SpawnSearch.findIfVanillaFailed(targets, samplers, cir.getReturnValue()).ifPresent(cir::setReturnValue);
    }
}
