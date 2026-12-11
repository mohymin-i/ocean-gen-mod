package com.oceandepths.worldgen;

import com.oceandepths.OceanDepths;
import net.minecraft.core.Holder;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Per-world structure placement.
 *
 * Structure sets are global registry entries, so overriding their JSON would
 * also change Default worlds. Instead, when a Continents overworld builds its
 * structure state, each random-spread placement is swapped for a rescaled
 * copy. Other world types keep vanilla placement, minus this mod's own
 * structures.
 *
 * Density is per unit area. Grid-based placements scale spacing and
 * separation by 1/sqrt(multiplier); frequency-based ones (spacing 1, such as
 * mineshafts and buried treasure) scale their frequency instead.
 *   - ocean monuments: x0.5 per area, so with ~2x the deep ocean the world-wide
 *     count stays near vanilla
 *   - ocean ruins:     x4
 *   - everything else: x2 (strongholds use concentric rings and are left alone)
 */
public final class ContinentsStructures {

    private static final double DEFAULT_MULTIPLIER = 2.0;
    private static final double OCEAN_MONUMENT_MULTIPLIER = 0.5;
    private static final double OCEAN_RUIN_MULTIPLIER = 4.0;

    private ContinentsStructures() {
    }

    /** Called right after a chunk generator creates its structure state, before any placement is computed. */
    public static void adjust(ChunkGenerator generator, ChunkGeneratorStructureState state) {
        List<Holder<StructureSet>> sets = state.possibleStructureSets;
        if (ContinentsWorldType.isContinents(generator)) {
            Map<StructureSet, Holder<StructureSet>> rescaled = new IdentityHashMap<>();
            List<Holder<StructureSet>> result = new ArrayList<>(sets.size());
            for (Holder<StructureSet> set : sets) {
                result.add(rescale(set, rescaled));
            }
            state.possibleStructureSets = List.copyOf(result);
        } else {
            List<Holder<StructureSet>> vanillaOnly = sets.stream().filter(set -> !isOwnStructureSet(set)).toList();
            if (vanillaOnly.size() != sets.size()) {
                state.possibleStructureSets = vanillaOnly;
            }
        }
    }

    static double densityMultiplier(Holder<StructureSet> set) {
        if (set.is(BuiltinStructureSets.OCEAN_MONUMENTS)) {
            return OCEAN_MONUMENT_MULTIPLIER;
        }
        if (set.is(BuiltinStructureSets.OCEAN_RUINS)) {
            return OCEAN_RUIN_MULTIPLIER;
        }
        if (isOwnStructureSet(set)) {
            return 1.0; // already tuned for Continents worlds
        }
        return DEFAULT_MULTIPLIER;
    }

    private static boolean isOwnStructureSet(Holder<StructureSet> set) {
        return set.unwrapKey().map(key -> key.identifier().getNamespace().equals(OceanDepths.MOD_ID)).orElse(false);
    }

    /**
     * Returns a holder for the rescaled set. Exclusion zones (pillager outposts
     * keep away from villages) are rewired to the rescaled copy of the other set
     * so they test against the same grid the world actually uses.
     */
    private static Holder<StructureSet> rescale(Holder<StructureSet> holder, Map<StructureSet, Holder<StructureSet>> done) {
        StructureSet set = holder.value();
        Holder<StructureSet> existing = done.get(set);
        if (existing != null) {
            return existing;
        }
        done.put(set, holder); // placeholder, breaks exclusion-zone cycles

        double multiplier = densityMultiplier(holder);
        if (!(set.placement() instanceof RandomSpreadStructurePlacement spread) || multiplier == 1.0) {
            return holder;
        }

        Optional<AbstractSpreadingStructurePlacement.ExclusionZone> exclusion = spread.exclusionZone()
            .map(zone -> new AbstractSpreadingStructurePlacement.ExclusionZone(rescale(zone.otherSet(), done), zone.chunkCount()));

        int spacing = spread.spacing();
        int separation = spread.separation();
        float frequency = spread.frequency();
        if (spacing > 1) {
            double linear = Math.sqrt(multiplier);
            spacing = Math.max(2, (int) Math.round(spacing / linear));
            separation = Math.min(spacing - 1, (int) Math.round(separation / linear));
        } else {
            frequency = (float) Math.min(1.0, frequency * multiplier);
        }

        RandomSpreadStructurePlacement placement = new RandomSpreadStructurePlacement(
            spread.locateOffset(), spread.frequencyReductionMethod(), frequency, spread.salt(),
            exclusion, spacing, separation, spread.spreadType());
        Holder<StructureSet> result = Holder.direct(new StructureSet(set.structures(), placement));
        done.put(set, result);
        return result;
    }
}
