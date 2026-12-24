package com.oceandepths.worldgen;

import com.oceandepths.OceanDepths;
import com.oceandepths.logic.PlacementScaling;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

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
 * mineshafts and buried treasure) scale their frequency instead (the
 * arithmetic is in PlacementScaling).
 *   - ocean monuments: x0.4 per area. Monuments need deep ocean, and Continents
 *     worlds have about 2.5x vanilla's share of it, so the world-wide count
 *     stays near vanilla (0.97x measured over 6 seeds; x0.5 gave 1.26x).
 *   - ocean ruins:     x4
 *   - everything else: x2 (strongholds use concentric rings and are left alone)
 *
 * Exclusion zones (pillager outposts keep 10 chunks away from village grid
 * points) shrink by the same linear factor as the grid they test against.
 * Otherwise the denser village grid would exclude most outposts and they would
 * end up about as dense as vanilla instead of x2.
 */
public final class ContinentsStructures {

    private static final double DEFAULT_MULTIPLIER = 2.0;
    private static final double OCEAN_MONUMENT_MULTIPLIER = 0.4;
    private static final double OCEAN_RUIN_MULTIPLIER = 4.0;

    /**
     * Minimum reach, in chunks, of map and /locate searches in Continents
     * worlds. Vanilla's radius counts placement grid cells, which already spans
     * thousands of chunks for grid-placed structures, but only 50 chunks for
     * treasure maps of per-chunk structures such as buried treasure. Measured
     * on Continents oceans, the nearest buried treasure is beyond 50 chunks
     * for about a quarter of shipwrecks and within 200 chunks for all of them.
     */
    private static final int MIN_SEARCH_CHUNKS = 200;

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

    /**
     * The search radius (in placement grid cells) for a map or /locate search.
     * In Continents worlds it is raised so the search reaches at least
     * MIN_SEARCH_CHUNKS for the most finely spaced wanted structure; for
     * grid-placed structures vanilla's radius already does, so only per-chunk
     * structures are affected. Other world types keep the requested radius.
     */
    public static int searchRadius(ChunkGenerator generator, ServerLevel level, HolderSet<Structure> wantedStructures, int requestedRadius) {
        if (!ContinentsWorldType.isContinents(generator)) {
            return requestedRadius;
        }
        return searchRadius(level.getChunkSource().getGeneratorState(), wantedStructures, requestedRadius);
    }

    /** The Continents search radius for a structure state (see above). */
    public static int searchRadius(ChunkGeneratorStructureState state, HolderSet<Structure> wantedStructures, int requestedRadius) {
        int minSpacing = Integer.MAX_VALUE;
        for (Holder<Structure> structure : wantedStructures) {
            for (StructurePlacement placement : state.getPlacementsForStructure(structure)) {
                if (placement instanceof RandomSpreadStructurePlacement spread) {
                    minSpacing = Math.min(minSpacing, spread.spacing());
                }
            }
        }
        if (minSpacing == Integer.MAX_VALUE) {
            return requestedRadius;
        }
        return PlacementScaling.searchRadius(requestedRadius, minSpacing, MIN_SEARCH_CHUNKS);
    }

    /** How many times vanilla's structures per area a set gets in Continents worlds. */
    public static double densityMultiplier(Holder<StructureSet> set) {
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
     * so they test against the same grid the world actually uses, and their
     * radius shrinks with that grid.
     *
     * ExclusionZone is deprecated in vanilla, but vanilla's pillager outposts
     * still use it, so the copies must carry it over.
     */
    @SuppressWarnings("deprecation")
    private static Holder<StructureSet> rescale(Holder<StructureSet> holder, Map<StructureSet, Holder<StructureSet>> done) {
        StructureSet set = holder.value();
        Holder<StructureSet> existing = done.get(set);
        if (existing != null) {
            return existing;
        }
        done.put(set, holder); // placeholder, breaks exclusion-zone cycles

        if (!(set.placement() instanceof RandomSpreadStructurePlacement spread)) {
            return holder;
        }

        double multiplier = densityMultiplier(holder);
        Optional<AbstractSpreadingStructurePlacement.ExclusionZone> exclusion = spread.exclusionZone().map(zone -> {
            int chunkCount = PlacementScaling.exclusionChunks(zone.chunkCount(), densityMultiplier(zone.otherSet()));
            return new AbstractSpreadingStructurePlacement.ExclusionZone(rescale(zone.otherSet(), done), chunkCount);
        });
        if (multiplier == 1.0 && exclusion.equals(spread.exclusionZone())) {
            return holder;
        }

        PlacementScaling.Grid grid = PlacementScaling.rescale(
            new PlacementScaling.Grid(spread.spacing(), spread.separation(), spread.frequency()), multiplier);

        RandomSpreadStructurePlacement placement = new RandomSpreadStructurePlacement(
            spread.locateOffset(), spread.frequencyReductionMethod(), grid.frequency(), spread.salt(),
            exclusion, grid.spacing(), grid.separation(), spread.spreadType());
        Holder<StructureSet> result = Holder.direct(new StructureSet(set.structures(), placement));
        done.put(set, result);
        return result;
    }
}
