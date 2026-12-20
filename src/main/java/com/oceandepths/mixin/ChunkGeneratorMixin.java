package com.oceandepths.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Pair;
import com.oceandepths.worldgen.ContinentsStructures;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Structure hooks for Continents worlds (see ContinentsStructures). Both are
 * no-ops for other world types, apart from dropping this mod's own structure
 * sets from them.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {

    /** Rescales structure placement without touching the global structure sets. */
    @Inject(method = "createState", at = @At("RETURN"))
    private void oceandepths$adjustStructureSets(HolderLookup<StructureSet> structureSets, RandomState randomState, long seed,
                                                 CallbackInfoReturnable<ChunkGeneratorStructureState> cir) {
        ContinentsStructures.adjust((ChunkGenerator) (Object) this, cir.getReturnValue());
    }

    /**
     * Widens map and /locate searches for structures that are placed per chunk
     * (buried treasure, mineshafts) so they reach across Continents oceans.
     */
    @WrapMethod(method = "findNearestMapStructure")
    private Pair<BlockPos, Holder<Structure>> oceandepths$widenSearch(ServerLevel level, HolderSet<Structure> wantedStructures, BlockPos pos,
                                                                       int maxSearchRadius, boolean createReference,
                                                                       Operation<Pair<BlockPos, Holder<Structure>>> original) {
        int radius = ContinentsStructures.searchRadius((ChunkGenerator) (Object) this, level, wantedStructures, maxSearchRadius);
        return original.call(level, wantedStructures, pos, radius, createReference);
    }
}
