package com.oceandepths.command;

import com.mojang.brigadier.CommandDispatcher;
import com.oceandepths.OceanDepths;
import com.oceandepths.worldgen.ContinentsWorldType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.LevelResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.IntStream;

/**
 * Developer tools for checking the generated world.
 *
 *   /oceandepths stats [chunk_radius]
 *       Generates a square of chunks around you and reports how much of the
 *       actual terrain surface is water, plus the ocean biome breakdown. Chunks
 *       load a batch at a time across server ticks, so large radii do not stall
 *       the server. /oceandepths stats stop cancels a running measurement.
 *
 *   /oceandepths map [block_radius] [blocks_per_pixel]
 *       Renders a biome map PNG centred on you straight from the generator's
 *       climate noise, without generating chunks, so it can cover tens of
 *       thousands of blocks in seconds. Saved under <world>/oceandepths/.
 *       Also prints how far the ocean is from land (beaches and rivers count as
 *       land), on average and at most.
 *
 *   /oceandepths relief [block_radius] [blocks_per_pixel]
 *       Renders a shaded height map centred on you (sea-floor depth below sea
 *       level, elevation above it) from the generator noise, to check that
 *       islands rise from undersea mountains rather than from a flat floor.
 *
 *   /oceandepths section [half_length] [blocks_per_pixel] [north_south]
 *       Renders a vertical cross-section through you (east-west by default)
 *       from the generator noise: stone, water, lava and air, one pixel per
 *       block vertically. Shows island profiles and any undercut land.
 *
 *   /oceandepths sample <density_function> [block_radius] [step]
 *       Evaluates a registered density function (e.g.
 *       oceandepths:continents/continents) on a grid centred on you at sea level
 *       and prints its percentiles, for tuning the terrain data files.
 *
 *   /oceandepths structures <structure> [block_radius]
 *       Counts how many of a structure would generate in a square centred on
 *       you, from this world's own placement grid (rescaled in Continents
 *       worlds) and the same biome checks /locate uses. When a structure set
 *       holds several structures (village types, city and abandoned city), it
 *       picks between them as vanilla does, so each is counted only where it
 *       wins. No chunks are generated.
 */
public class OceanDepthsCommand {

    private static final int DEFAULT_STATS_RADIUS = 32;
    private static final int MAX_STATS_RADIUS = 128;
    private static final int STATS_BATCH_SIZE = 64;
    private static final int DEFAULT_MAP_RADIUS = 8192;
    private static final int MAX_MAP_RADIUS = 65536;
    private static final int DEFAULT_MAP_SCALE = 32;
    private static final int MAX_MAP_PIXELS = 2048;
    private static final int DEFAULT_RELIEF_RADIUS = 2048;
    private static final int DEFAULT_RELIEF_SCALE = 8;
    private static final int DEFAULT_SECTION_HALF_LENGTH = 512;
    private static final int DEFAULT_SAMPLE_RADIUS = 8192;
    private static final int DEFAULT_SAMPLE_STEP = 32;
    private static final int MAX_SAMPLES = 4_000_000;
    private static final int DEFAULT_STRUCTURE_RADIUS = 16384;
    private static final int[][] SAMPLE_OFFSETS = {
        {4, 4}, {4, 12}, {12, 4}, {12, 12}
    };

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("oceandepths")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .then(Commands.literal("stats")
                    .executes(ctx -> runStats(ctx.getSource(), DEFAULT_STATS_RADIUS))
                    .then(Commands.literal("stop")
                        .executes(ctx -> stopStats(ctx.getSource())))
                    .then(Commands.argument("chunk_radius", IntegerArgument.integer(1, MAX_STATS_RADIUS))
                        .executes(ctx -> runStats(ctx.getSource(), IntegerArgument.getInteger(ctx, "chunk_radius")))))
                .then(Commands.literal("map")
                    .executes(ctx -> runMap(ctx.getSource(), DEFAULT_MAP_RADIUS, DEFAULT_MAP_SCALE))
                    .then(Commands.argument("block_radius", IntegerArgument.integer(256, MAX_MAP_RADIUS))
                        .executes(ctx -> runMap(ctx.getSource(), IntegerArgument.getInteger(ctx, "block_radius"), DEFAULT_MAP_SCALE))
                        .then(Commands.argument("blocks_per_pixel", IntegerArgument.integer(4, 512))
                            .executes(ctx -> runMap(ctx.getSource(),
                                IntegerArgument.getInteger(ctx, "block_radius"),
                                IntegerArgument.getInteger(ctx, "blocks_per_pixel"))))))
                .then(Commands.literal("relief")
                    .executes(ctx -> runRelief(ctx.getSource(), DEFAULT_RELIEF_RADIUS, DEFAULT_RELIEF_SCALE))
                    .then(Commands.argument("block_radius", IntegerArgument.integer(64, MAX_MAP_RADIUS))
                        .executes(ctx -> runRelief(ctx.getSource(), IntegerArgument.getInteger(ctx, "block_radius"), DEFAULT_RELIEF_SCALE))
                        .then(Commands.argument("blocks_per_pixel", IntegerArgument.integer(1, 512))
                            .executes(ctx -> runRelief(ctx.getSource(),
                                IntegerArgument.getInteger(ctx, "block_radius"),
                                IntegerArgument.getInteger(ctx, "blocks_per_pixel"))))))
                .then(Commands.literal("section")
                    .executes(ctx -> runSection(ctx.getSource(), DEFAULT_SECTION_HALF_LENGTH, 1, Direction.Axis.X))
                    .then(Commands.argument("half_length", IntegerArgument.integer(16, MAX_MAP_RADIUS))
                        .executes(ctx -> runSection(ctx.getSource(), IntegerArgument.getInteger(ctx, "half_length"), 1, Direction.Axis.X))
                        .then(Commands.argument("blocks_per_pixel", IntegerArgument.integer(1, 64))
                            .executes(ctx -> runSection(ctx.getSource(),
                                IntegerArgument.getInteger(ctx, "half_length"),
                                IntegerArgument.getInteger(ctx, "blocks_per_pixel"), Direction.Axis.X))
                            .then(Commands.literal("north_south")
                                .executes(ctx -> runSection(ctx.getSource(),
                                    IntegerArgument.getInteger(ctx, "half_length"),
                                    IntegerArgument.getInteger(ctx, "blocks_per_pixel"), Direction.Axis.Z))))))
                .then(Commands.literal("structures")
                    .then(Commands.argument("structure", IdentifierArgument.id())
                        .executes(ctx -> runStructures(ctx.getSource(), IdentifierArgument.getId(ctx, "structure"), DEFAULT_STRUCTURE_RADIUS))
                        .then(Commands.argument("block_radius", IntegerArgument.integer(256, MAX_MAP_RADIUS))
                            .executes(ctx -> runStructures(ctx.getSource(), IdentifierArgument.getId(ctx, "structure"),
                                IntegerArgument.getInteger(ctx, "block_radius"))))))
                .then(Commands.literal("sample")
                    .then(Commands.argument("density_function", IdentifierArgument.id())
                        .executes(ctx -> runSample(ctx.getSource(), IdentifierArgument.getId(ctx, "density_function"),
                            DEFAULT_SAMPLE_RADIUS, DEFAULT_SAMPLE_STEP))
                        .then(Commands.argument("block_radius", IntegerArgument.integer(16, MAX_MAP_RADIUS))
                            .executes(ctx -> runSample(ctx.getSource(), IdentifierArgument.getId(ctx, "density_function"),
                                IntegerArgument.getInteger(ctx, "block_radius"), DEFAULT_SAMPLE_STEP))
                            .then(Commands.argument("step", IntegerArgument.integer(1, 4096))
                                .executes(ctx -> runSample(ctx.getSource(), IdentifierArgument.getId(ctx, "density_function"),
                                    IntegerArgument.getInteger(ctx, "block_radius"),
                                    IntegerArgument.getInteger(ctx, "step")))))))
        );
    }

    // -----------------------------------------------------------------------
    // /oceandepths stats
    // -----------------------------------------------------------------------

    /** Called once at mod initialization. */
    public static void registerEvents() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (statsJob != null && statsJob.server == server) {
                statsJob.tick();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (statsJob != null && statsJob.server == server) {
                statsJob.releaseTickets();
                statsJob = null;
            }
        });
    }

    private static StatsJob statsJob;

    private static int runStats(CommandSourceStack source, int radius) {
        if (statsJob != null) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "A measurement is already running (%,d / %,d chunks). Use /oceandepths stats stop to cancel it.",
                statsJob.done, statsJob.total)));
            return 0;
        }
        var pos = source.getPosition();
        int centerChunkX = (int) Math.floor(pos.x) >> 4;
        int centerChunkZ = (int) Math.floor(pos.z) >> 4;
        statsJob = new StatsJob(source, centerChunkX, centerChunkZ, radius);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Measuring %,d chunks around chunk [%d, %d]...", statsJob.total, centerChunkX, centerChunkZ)), false);
        return 1;
    }

    private static int stopStats(CommandSourceStack source) {
        if (statsJob == null) {
            source.sendFailure(Component.literal("No measurement is running."));
            return 0;
        }
        long done = statsJob.done;
        long total = statsJob.total;
        statsJob.releaseTickets();
        statsJob = null;
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Measurement stopped after %,d / %,d chunks.", done, total)), false);
        return 1;
    }

    /** One /oceandepths stats run: loads chunks in batches and samples them as they finish generating. */
    private static final class StatsJob {
        final MinecraftServer server;
        final ServerLevel level;
        final ServerChunkCache chunks;
        final CommandSourceStack source;
        final Queue<ChunkPos> pending = new ArrayDeque<>();
        final List<ChunkPos> loading = new ArrayList<>();
        final OceanTally tally = new OceanTally();
        final long total;
        long done;
        long lastReport;
        long waterSurface;

        StatsJob(CommandSourceStack source, int centerChunkX, int centerChunkZ, int radius) {
            this.server = source.getServer();
            this.level = source.getLevel();
            this.chunks = level.getChunkSource();
            this.source = source;
            for (int chunkX = centerChunkX - radius; chunkX <= centerChunkX + radius; chunkX++) {
                for (int chunkZ = centerChunkZ - radius; chunkZ <= centerChunkZ + radius; chunkZ++) {
                    pending.add(new ChunkPos(chunkX, chunkZ));
                }
            }
            this.total = pending.size();
        }

        void tick() {
            Iterator<ChunkPos> it = loading.iterator();
            while (it.hasNext()) {
                ChunkPos pos = it.next();
                LevelChunk chunk = chunks.getChunkNow(pos.x(), pos.z());
                if (chunk != null) {
                    sample(pos);
                    chunks.removeTicketWithRadius(ChunkTickets.LOAD_ONLY, pos, 0);
                    it.remove();
                }
            }
            while (loading.size() < STATS_BATCH_SIZE && !pending.isEmpty()) {
                ChunkPos pos = pending.poll();
                if (chunks.getChunkNow(pos.x(), pos.z()) != null) {
                    sample(pos);
                } else {
                    chunks.addTicketWithRadius(ChunkTickets.LOAD_ONLY, pos, 0);
                    loading.add(pos);
                }
            }

            if (pending.isEmpty() && loading.isEmpty()) {
                statsJob = null;
                double water = percentage(waterSurface, tally.samples);
                source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "Ocean Depths stats (%s): %,d chunks. Water surface %.1f%%. %s",
                    worldTypeName(level), total, water, tally.summary())), false);
            } else if (done - lastReport >= Math.max(1000, total / 10)) {
                lastReport = done;
                long snapshot = done;
                source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Measured %,d / %,d chunks...", snapshot, total)), false);
            }
        }

        private void sample(ChunkPos pos) {
            int seaLevel = level.getSeaLevel();
            for (int[] offset : SAMPLE_OFFSETS) {
                int x = pos.getMinBlockX() + offset[0];
                int z = pos.getMinBlockZ() + offset[1];
                int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                if (surfaceY >= seaLevel - 1 && level.getBlockState(new BlockPos(x, surfaceY, z)).is(Blocks.WATER)) {
                    waterSurface++;
                }
                tally.add(level.getBiome(new BlockPos(x, seaLevel, z)));
            }
            done++;
        }

        void releaseTickets() {
            for (ChunkPos pos : loading) {
                chunks.removeTicketWithRadius(ChunkTickets.LOAD_ONLY, pos, 0);
            }
            loading.clear();
            pending.clear();
        }
    }

    // -----------------------------------------------------------------------
    // /oceandepths map
    // -----------------------------------------------------------------------

    private static int runMap(CommandSourceStack source, int radius, int scale) {
        ServerLevel level = source.getLevel();
        MinecraftServer server = source.getServer();
        int size = (2 * radius) / scale;
        if (size > MAX_MAP_PIXELS) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "Map would be %dx%d pixels; the limit is %d. Use a larger blocks_per_pixel.", size, size, MAX_MAP_PIXELS)));
            return 0;
        }

        BlockPos center = BlockPos.containing(source.getPosition());
        RandomState randomState = level.getChunkSource().randomState();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        BiomeSource biomeSource = generator.getBiomeSource();
        DensityFunction surface = generator instanceof NoiseBasedChunkGenerator noise
            ? noise.generatorSettings().value().noiseRouter().chunkSurfaceLevel()
            : null;
        int seaLevel = level.getSeaLevel();
        Path out = server.getWorldPath(LevelResource.ROOT).resolve(OceanDepths.MOD_ID)
            .resolve(String.format(Locale.ROOT, "map_%d_%d_r%d.png", center.getX(), center.getZ(), radius)).normalize();
        String worldType = worldTypeName(level);

        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Rendering %dx%d biome map (%d blocks/pixel)...", size, size, scale)), false);

        CompletableFuture.supplyAsync(() -> {
            try {
                String summary = renderMap(randomState, biomeSource, surface, seaLevel, center, radius, scale, size, out);
                return Component.literal(String.format(Locale.ROOT, "Saved %s (%s). %s", out, worldType, summary));
            } catch (Exception e) {
                OceanDepths.LOGGER.error("Failed to render ocean map", e);
                return Component.literal("Map rendering failed: " + e.getMessage());
            }
        }, Util.backgroundExecutor()).thenAcceptAsync(message -> source.sendSuccess(() -> message, false), server);
        return 1;
    }

    private static String renderMap(RandomState randomState, BiomeSource biomeSource, DensityFunction surface, int seaLevel, BlockPos center,
                                    int radius, int scale, int size, Path out) throws Exception {
        // The uncached resolver and sampler keep no per-thread state, so rows can be sampled in parallel.
        NoiseBiomeResolver biomes = biomeSource.createUncachedResolver(randomState);
        @SuppressWarnings("unchecked")
        Holder<Biome>[] biomeGrid = (Holder<Biome>[]) new Holder[size * size];
        int[] surfaceGrid = new int[size * size];
        IntStream.range(0, size).parallel().forEach(pz -> {
            for (int px = 0; px < size; px++) {
                int x = center.getX() - radius + px * scale;
                int z = center.getZ() - radius + pz * scale;
                int surfaceY = surface == null ? seaLevel : (int) randomState.sampleBlockValueUncached(surface, x, 0, z);
                int y = Math.max(seaLevel, surfaceY);
                biomeGrid[pz * size + px] = biomes.getNoiseBiome(x >> 2, y >> 2, z >> 2);
                surfaceGrid[pz * size + px] = surfaceY;
            }
        });

        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        OceanTally tally = new OceanTally();
        boolean[] ocean = new boolean[size * size];
        for (int i = 0; i < biomeGrid.length; i++) {
            Holder<Biome> biome = biomeGrid[i];
            tally.add(biome);
            ocean[i] = biome.is(BiomeTags.IS_OCEAN);
            image.setRGB(i % size, i / size, mapColor(biome, surfaceGrid[i], seaLevel));
        }
        int mid = size / 2;
        image.setRGB(mid, mid, 0xFF0000);

        Files.createDirectories(out.getParent());
        ImageIO.write(image, "png", out.toFile());
        return tally.summary() + distanceToLandSummary(ocean, size, scale);
    }

    /**
     * How far ocean samples are from the nearest non-ocean sample (land, beach or
     * river), using an exact Euclidean distance transform over the map grid.
     * Land beyond the map edge is not seen, so use a large map.
     */
    private static String distanceToLandSummary(boolean[] ocean, int size, int scale) {
        double far = 1.0e20;
        double[] squared = new double[size * size];
        boolean anyLand = false;
        boolean anyOcean = false;
        for (int i = 0; i < squared.length; i++) {
            squared[i] = ocean[i] ? far : 0.0;
            anyLand |= !ocean[i];
            anyOcean |= ocean[i];
        }
        if (!anyLand || !anyOcean) {
            return "";
        }
        double[] line = new double[size];
        double[] result = new double[size];
        int[] parabolas = new int[size];
        double[] bounds = new double[size + 1];
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) line[z] = squared[z * size + x];
            squaredDistance1d(line, result, parabolas, bounds, size);
            for (int z = 0; z < size; z++) squared[z * size + x] = result[z];
        }
        for (int z = 0; z < size; z++) {
            System.arraycopy(squared, z * size, line, 0, size);
            squaredDistance1d(line, result, parabolas, bounds, size);
            System.arraycopy(result, 0, squared, z * size, size);
        }
        double sum = 0.0;
        double max = 0.0;
        long count = 0;
        for (int i = 0; i < squared.length; i++) {
            if (ocean[i]) {
                double distance = Math.sqrt(squared[i]) * scale;
                sum += distance;
                max = Math.max(max, distance);
                count++;
            }
        }
        return String.format(Locale.ROOT, " Ocean is on average %,.0f blocks from land, %,.0f at most.", sum / count, max);
    }

    /** One pass of the Felzenszwalb-Huttenlocher squared distance transform (lower envelope of parabolas). */
    private static void squaredDistance1d(double[] f, double[] d, int[] v, double[] z, int n) {
        int k = 0;
        v[0] = 0;
        z[0] = Double.NEGATIVE_INFINITY;
        z[1] = Double.POSITIVE_INFINITY;
        for (int q = 1; q < n; q++) {
            double s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * (q - v[k]));
            while (s <= z[k]) {
                k--;
                s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * (q - v[k]));
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = Double.POSITIVE_INFINITY;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) k++;
            double offset = q - v[k];
            d[q] = offset * offset + f[v[k]];
        }
    }

    private static int mapColor(Holder<Biome> biome, int surfaceY, int seaLevel) {
        if (biome.is(BiomeTags.IS_OCEAN)) {
            int base;
            if (biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN)) base = 0x8C8CC8;
            else if (biome.is(Biomes.COLD_OCEAN) || biome.is(Biomes.DEEP_COLD_OCEAN)) base = 0x2E4C9A;
            else if (biome.is(Biomes.WARM_OCEAN) || biome.is(Biomes.LUKEWARM_OCEAN) || biome.is(Biomes.DEEP_LUKEWARM_OCEAN)) base = 0x2A86B8;
            else base = 0x1F4796;
            // Deeper water is darker.
            return shade(base, clamp(0.45 + (surfaceY + 20) / 120.0, 0.45, 1.0));
        }
        int base;
        if (biome.is(BiomeTags.IS_BEACH)) base = 0xE6D9A2;
        else if (biome.is(BiomeTags.IS_RIVER)) base = 0x3A78D0;
        else if (biome.is(Biomes.MUSHROOM_FIELDS)) base = 0xB060B0;
        else if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS)) base = 0xD3A452;
        else if (biome.is(BiomeTags.IS_JUNGLE)) base = 0x2F8A22;
        else if (biome.is(BiomeTags.IS_SAVANNA)) base = 0xB4B054;
        else if (biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP)) base = 0x4A6A44;
        else if (biome.is(BiomeTags.IS_MOUNTAIN)) base = 0xA0A0A0;
        else if (biome.is(Biomes.SNOWY_PLAINS) || biome.is(Biomes.ICE_SPIKES) || biome.is(Biomes.SNOWY_TAIGA)) base = 0xEEEEEE;
        else if (biome.is(BiomeTags.IS_TAIGA)) base = 0x356A45;
        else if (biome.is(BiomeTags.IS_FOREST)) base = 0x3F8A35;
        else base = 0x7DBE52;
        // Higher land is lighter.
        return shade(base, clamp(0.8 + (surfaceY - seaLevel) / 250.0, 0.7, 1.2));
    }

    // -----------------------------------------------------------------------
    // /oceandepths relief and /oceandepths section
    // -----------------------------------------------------------------------

    private static int runRelief(CommandSourceStack source, int radius, int scale) {
        int size = (2 * radius) / scale;
        if (size > MAX_MAP_PIXELS) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "Relief map would be %dx%d pixels; the limit is %d. Use a larger blocks_per_pixel.", size, size, MAX_MAP_PIXELS)));
            return 0;
        }
        if (size < 1) {
            source.sendFailure(Component.literal("Relief map would be less than one pixel wide. Use a smaller blocks_per_pixel."));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        Path out = outputPath(source, String.format(Locale.ROOT, "relief_%d_%d_r%d.png", center.getX(), center.getZ(), radius));
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Rendering %dx%d relief map (%d blocks/pixel)...", size, size, scale)), false);
        return renderInBackground(source, out, "Relief map", () -> TerrainImages.renderRelief(
            level.getChunkSource().getGenerator(), level.getChunkSource().randomState(), level, level.getSeaLevel(),
            center, radius, scale, size, out));
    }

    private static int runSection(CommandSourceStack source, int halfLength, int scale, Direction.Axis axis) {
        int width = (2 * halfLength) / scale;
        if (width > 4 * MAX_MAP_PIXELS) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "Section would be %d pixels wide; the limit is %d. Use a larger blocks_per_pixel.", width, 4 * MAX_MAP_PIXELS)));
            return 0;
        }
        if (width < 1) {
            source.sendFailure(Component.literal("Section would be less than one pixel wide. Use a smaller blocks_per_pixel."));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        String direction = axis == Direction.Axis.X ? "ew" : "ns";
        Path out = outputPath(source, String.format(Locale.ROOT, "section_%s_%d_%d_l%d.png", direction, center.getX(), center.getZ(), halfLength));
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Rendering %s cross-section, %d blocks each way (%d blocks/pixel)...",
            axis == Direction.Axis.X ? "east-west" : "north-south", halfLength, scale)), false);
        return renderInBackground(source, out, "Section", () -> TerrainImages.renderSection(
            level.getChunkSource().getGenerator(), level.getChunkSource().randomState(), level, level.getSeaLevel(),
            center, halfLength, scale, axis, out));
    }

    // -----------------------------------------------------------------------
    // /oceandepths sample
    // -----------------------------------------------------------------------

    private static int runSample(CommandSourceStack source, Identifier id, int radius, int step) {
        int side = (2 * radius) / step + 1;
        if ((long) side * side > MAX_SAMPLES) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "That is %,d samples; the limit is %,d. Use a larger step.", (long) side * side, MAX_SAMPLES)));
            return 0;
        }
        var function = source.getServer().registryAccess().lookupOrThrow(Registries.DENSITY_FUNCTION)
            .get(ResourceKey.create(Registries.DENSITY_FUNCTION, id));
        if (function.isEmpty()) {
            source.sendFailure(Component.literal("Unknown density function " + id));
            return 0;
        }
        ServerLevel level = source.getLevel();
        RandomState randomState = level.getChunkSource().randomState();
        DensityFunction densityFunction = function.get().value();
        BlockPos center = BlockPos.containing(source.getPosition());
        int y = level.getSeaLevel();
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Sampling %s on a %dx%d grid (every %d blocks)...", id, side, side, step)), false);
        CompletableFuture.supplyAsync(() -> {
            float[] values = new float[side * side];
            IntStream.range(0, side).parallel().forEach(iz -> {
                for (int ix = 0; ix < side; ix++) {
                    values[iz * side + ix] = randomState.sampleBlockValueUncached(densityFunction,
                        center.getX() - radius + ix * step, y, center.getZ() - radius + iz * step);
                }
            });
            Arrays.sort(values);
            double sum = 0;
            for (float v : values) {
                sum += v;
            }
            StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "%s: mean %.4f, min %.4f", id, sum / values.length, values[0]));
            for (double q : new double[] {0.01, 0.05, 0.10, 0.25, 0.50, 0.75, 0.90, 0.95, 0.99}) {
                text.append(String.format(Locale.ROOT, ", p%d %.4f", Math.round(q * 100), values[(int) (q * (values.length - 1))]));
            }
            text.append(String.format(Locale.ROOT, ", max %.4f.", values[values.length - 1]));
            return Component.literal(text.toString());
        }, Util.backgroundExecutor()).exceptionally(e -> {
            OceanDepths.LOGGER.error("Failed to sample {}", id, e);
            return Component.literal("Sampling failed: " + e.getMessage());
        }).thenAcceptAsync(message -> source.sendSuccess(() -> message, false), level.getServer());
        return 1;
    }

    // -----------------------------------------------------------------------
    // /oceandepths structures
    // -----------------------------------------------------------------------

    private static int runStructures(CommandSourceStack source, Identifier id, int radius) {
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
        String worldType = worldTypeName(level);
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

    private interface ImageJob {
        String render() throws Exception;
    }

    private static Path outputPath(CommandSourceStack source, String fileName) {
        return source.getServer().getWorldPath(LevelResource.ROOT).resolve(OceanDepths.MOD_ID).resolve(fileName).normalize();
    }

    private static int renderInBackground(CommandSourceStack source, Path out, String what, ImageJob job) {
        MinecraftServer server = source.getServer();
        String worldType = worldTypeName(source.getLevel());
        CompletableFuture.supplyAsync(() -> {
            try {
                String summary = job.render();
                return Component.literal(String.format(Locale.ROOT, "Saved %s (%s). %s", out, worldType, summary));
            } catch (Exception e) {
                OceanDepths.LOGGER.error("Failed to render {}", what, e);
                return Component.literal(what + " rendering failed: " + e.getMessage());
            }
        }, Util.backgroundExecutor()).thenAcceptAsync(message -> source.sendSuccess(() -> message, false), server);
        return 1;
    }

    // -----------------------------------------------------------------------
    // Shared helpers
    // -----------------------------------------------------------------------

    private static String worldTypeName(ServerLevel level) {
        return ContinentsWorldType.isContinents(level.getChunkSource().getGenerator()) ? "Continents world" : "not a Continents world";
    }

    private static final class OceanTally {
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
    }

    private static int shade(int rgb, double factor) {
        int r = (int) Math.min(255, ((rgb >> 16) & 0xFF) * factor);
        int g = (int) Math.min(255, ((rgb >> 8) & 0xFF) * factor);
        int b = (int) Math.min(255, (rgb & 0xFF) * factor);
        return (r << 16) | (g << 8) | b;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double percentage(long value, long total) {
        return total == 0 ? 0.0 : 100.0 * value / total;
    }
}
