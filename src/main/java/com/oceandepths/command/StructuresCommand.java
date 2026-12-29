package com.oceandepths.command;

import com.oceandepths.OceanDepths;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** {@code /oceandepths structures}: counts structures on the real placement grid. */
final class StructuresCommand {

    static final int DEFAULT_STRUCTURE_RADIUS = 16384;

    private StructuresCommand() {
    }

    static int runStructures(CommandSourceStack source, Identifier id, int radius) {
        MinecraftServer server = source.getServer();
        var found = server.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(ResourceKey.create(Registries.STRUCTURE, id));
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("Unknown structure " + id));
            return 0;
        }
        Holder<Structure> structure = found.get();
        ResourceKey<Structure> key = ResourceKey.create(Registries.STRUCTURE, id);
        ServerLevel level = source.getLevel();
        ServerChunkCache chunkSource = level.getChunkSource();
        ChunkGeneratorStructureState state = chunkSource.getGeneratorState();
        // The state's own sets, so Continents worlds count on their rescaled grids.
        List<StructureSet> sets = state.possibleStructureSets().stream()
            .map(Holder::value)
            .filter(set -> set.placement() instanceof RandomSpreadStructurePlacement
                && set.structures().stream().anyMatch(entry -> entry.structure().is(key)))
            .toList();
        if (sets.isEmpty()) {
            source.sendFailure(Component.literal(id + " is not placed on a random-spread grid in this dimension."));
            return 0;
        }

        BlockPos center = BlockPos.containing(source.getPosition());
        int minChunkX = (center.getX() - radius) >> 4;
        int maxChunkX = (center.getX() + radius) >> 4;
        int minChunkZ = (center.getZ() - radius) >> 4;
        int maxChunkZ = (center.getZ() + radius) >> 4;
        ChunkGenerator generator = chunkSource.getGenerator();
        RandomState randomState = chunkSource.randomState();
        long seed = state.getLevelSeed();
        String worldType = CommandSupport.worldTypeName(level);
        int firstSpacing = ((RandomSpreadStructurePlacement) sets.getFirst().placement()).spacing();
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Counting %s within %,d blocks (spacing %d chunks)...", id, radius, firstSpacing)), false);

        CompletableFuture.supplyAsync(() -> {
            Climate.Sampler sampler = randomState.createClimateSampler(SamplerContext.builder().enableCaches().build());
            long cells = 0;
            long generated = 0;
            for (StructureSet set : sets) {
                RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) set.placement();
                int spacing = placement.spacing();
                for (int gridX = Math.floorDiv(minChunkX, spacing); gridX <= Math.floorDiv(maxChunkX, spacing); gridX++) {
                    for (int gridZ = Math.floorDiv(minChunkZ, spacing); gridZ <= Math.floorDiv(maxChunkZ, spacing); gridZ++) {
                        ChunkPos chunk = placement.getPotentialStructureChunk(seed, gridX * spacing, gridZ * spacing);
                        if (chunk.x() < minChunkX || chunk.x() > maxChunkX || chunk.z() < minChunkZ || chunk.z() > maxChunkZ) {
                            continue;
                        }
                        cells++;
                        // Frequency and exclusion zones, then the set's pick and the structure's own biome and terrain checks.
                        if (placement.isStructureChunk(state, chunk.x(), chunk.z())) {
                            Holder<Structure> picked = pickStructure(set, seed, chunk, candidate -> candidate.value().findValidGenerationPoint(
                                new Structure.GenerationContext(server.registryAccess(), generator, generator.getBiomeSource(), sampler,
                                    randomState, server.getStructureTemplateManager(), seed, chunk, level,
                                    candidate.value().biomes()::contains)).isPresent());
                            if (picked != null && picked.is(key)) {
                                generated++;
                            }
                        }
                    }
                }
            }
            double side = 2.0 * radius;
            return Component.literal(String.format(Locale.ROOT,
                "%s (%s): %,d in %,d x %,d blocks (%.1f per 10,000 x 10,000 blocks), from %,d placement grid cells.",
                id, worldType, generated, (int) side, (int) side, generated * 1.0e8 / (side * side), cells));
        }, Util.backgroundExecutor()).exceptionally(e -> {
            OceanDepths.LOGGER.error("Failed to count {}", id, e);
            return Component.literal("Counting failed: " + e.getMessage());
        }).thenAcceptAsync(message -> source.sendSuccess(() -> message, false), server);
        return 1;
    }

    /**
     * The structure a set generates in a chunk, chosen as
     * {@link StructureSet#tryGenerateStartInChunk} does: a weighted pick seeded
     * from the chunk, dropping each choice that cannot generate until one can.
     */
    private static Holder<Structure> pickStructure(StructureSet set, long seed, ChunkPos chunk, Predicate<Holder<Structure>> canGenerate) {
        List<StructureSet.StructureSelectionEntry> options = new ArrayList<>(set.structures());
        if (options.size() == 1) {
            Holder<Structure> only = options.getFirst().structure();
            return canGenerate.test(only) ? only : null;
        }
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
        random.setLargeFeatureSeed(seed, chunk.x(), chunk.z());
        int total = options.stream().mapToInt(StructureSet.StructureSelectionEntry::weight).sum();
        while (!options.isEmpty()) {
            int choice = random.nextInt(total);
            int index = 0;
            for (StructureSet.StructureSelectionEntry option : options) {
                choice -= option.weight();
                if (choice < 0) {
                    break;
                }
                index++;
            }
            StructureSet.StructureSelectionEntry selected = options.get(index);
            if (canGenerate.test(selected.structure())) {
                return selected.structure();
            }
            options.remove(index);
            total -= selected.weight();
        }
        return null;
    }
}
