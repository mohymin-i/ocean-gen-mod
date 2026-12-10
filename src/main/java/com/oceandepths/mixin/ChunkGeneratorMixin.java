package com.oceandepths.mixin;

import com.oceandepths.worldgen.ContinentsStructures;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hands each new structure state to ContinentsStructures so placement can be
 * rescaled for Continents worlds without touching the global structure sets.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {

    @Inject(method = "createState", at = @At("RETURN"))
    private void oceandepths$adjustStructureSets(HolderLookup<StructureSet> structureSets, RandomState randomState, long seed,
                                                 CallbackInfoReturnable<ChunkGeneratorStructureState> cir) {
        ContinentsStructures.adjust((ChunkGenerator) (Object) this, cir.getReturnValue());
    }
}
