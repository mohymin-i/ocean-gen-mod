package com.oceandepths.mixin;

import com.oceandepths.worldgen.SpawnSearch;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Falls back to a wider land search when vanilla's 2048-block spawn search
 * ends up in open ocean (see SpawnSearch).
 */
@Mixin(Climate.class)
public abstract class ClimateMixin {

    @Inject(method = "findSpawnPosition", at = @At("RETURN"), cancellable = true)
    private static void oceandepths$searchFurtherForLand(List<Climate.ParameterPoint> targets, Climate.Sampler sampler,
                                                         CallbackInfoReturnable<BlockPos> cir) {
        SpawnSearch.findIfVanillaFailed(targets, sampler, cir.getReturnValue()).ifPresent(cir::setReturnValue);
    }
}
