package com.oceandepths.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.arguments.IntegerArgument;
import com.oceandepths.OceanDepths;
import com.oceandepths.worldgen.ContinentsWorldType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Util;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.storage.LevelResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * Developer tools for checking the generated world.
 *
 *   /oceandepths stats [chunk_radius]
 *       Force-generates a square of chunks around you and reports how much of
 *       the actual terrain surface is water, plus the ocean biome breakdown.
 *
 *   /oceandepths map [block_radius] [blocks_per_pixel]
 *       Renders a biome map PNG centred on you straight from the generator's
 *       climate noise, without generating chunks, so it can cover tens of
 *       thousands of blocks in seconds. Saved under <world>/oceandepths/.
 */
public class OceanDepthsCommand {

    private static final int DEFAULT_STATS_RADIUS = 32;
    private static final int MAX_STATS_RADIUS = 128;
    private static final int DEFAULT_MAP_RADIUS = 8192;
    private static final int MAX_MAP_RADIUS = 65536;
    private static final int DEFAULT_MAP_SCALE = 32;
    private static final int MAX_MAP_PIXELS = 2048;
    private static final int[][] SAMPLE_OFFSETS = {
        {4, 4}, {4, 12}, {12, 4}, {12, 12}
    };

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("oceandepths")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .then(Commands.literal("stats")
                    .executes(ctx -> runStats(ctx.getSource(), DEFAULT_STATS_RADIUS))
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
        );
    }

    // -----------------------------------------------------------------------
    // /oceandepths stats
    // -----------------------------------------------------------------------

    private static int runStats(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        int seaLevel = level.getSeaLevel();
        var pos = source.getPosition();
        int centerChunkX = (int) Math.floor(pos.x) >> 4;
        int centerChunkZ = (int) Math.floor(pos.z) >> 4;

        OceanTally tally = new OceanTally();
        long waterSurface = 0;

        for (int chunkX = centerChunkX - radius; chunkX <= centerChunkX + radius; chunkX++) {
            for (int chunkZ = centerChunkZ - radius; chunkZ <= centerChunkZ + radius; chunkZ++) {
                level.getChunk(chunkX, chunkZ);
                for (int[] offset : SAMPLE_OFFSETS) {
                    int x = chunkX * 16 + offset[0];
                    int z = chunkZ * 16 + offset[1];
                    int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                    if (surfaceY >= seaLevel - 1 && level.getBlockState(new BlockPos(x, surfaceY, z)).is(Blocks.WATER)) {
                        waterSurface++;
                    }
                    tally.add(level.getBiome(new BlockPos(x, seaLevel, z)));
                }
            }
        }

        long chunks = (2L * radius + 1) * (2L * radius + 1);
        double water = percentage(waterSurface, tally.samples);
        source.sendSuccess(() -> Component.literal(String.format(
            "Ocean Depths stats (%s): %,d chunks. Water surface %.1f%%. %s",
            worldTypeName(level), chunks, water, tally.summary())), false);
        return 1;
    }

    // -----------------------------------------------------------------------
    // /oceandepths map
    // -----------------------------------------------------------------------

    private static int runMap(CommandSourceStack source, int radius, int scale) {
        ServerLevel level = source.getLevel();
        MinecraftServer server = source.getServer();
        int size = (2 * radius) / scale;
        if (size > MAX_MAP_PIXELS) {
            source.sendFailure(Component.literal(String.format(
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
            .resolve(String.format("map_%d_%d_r%d.png", center.getX(), center.getZ(), radius)).normalize();
        String worldType = worldTypeName(level);

        source.sendSuccess(() -> Component.literal(String.format(
            "Rendering %dx%d biome map (%d blocks/pixel)...", size, size, scale)), false);

        CompletableFuture.supplyAsync(() -> {
            try {
                String summary = renderMap(randomState, biomeSource, surface, seaLevel, center, radius, scale, size, out);
                return Component.literal(String.format("Saved %s (%s). %s", out, worldType, summary));
            } catch (Exception e) {
                OceanDepths.LOGGER.error("Failed to render ocean map", e);
                return Component.literal("Map rendering failed: " + e.getMessage());
            }
        }, Util.backgroundExecutor()).thenAcceptAsync(message -> source.sendSuccess(() -> message, false), server);
        return 1;
    }

    private static String renderMap(RandomState randomState, BiomeSource biomeSource, DensityFunction surface, int seaLevel, BlockPos center,
                                    int radius, int scale, int size, Path out) throws Exception {
        NoiseBiomeResolver biomes = biomeSource.createUncachedResolver(randomState);
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        OceanTally tally = new OceanTally();

        for (int pz = 0; pz < size; pz++) {
            for (int px = 0; px < size; px++) {
                int x = center.getX() - radius + px * scale;
                int z = center.getZ() - radius + pz * scale;
                int surfaceY = surface == null ? seaLevel : (int) randomState.sampleBlockValueUncached(surface, x, 0, z);
                int y = Math.max(seaLevel, surfaceY);
                Holder<Biome> biome = biomes.getNoiseBiome(x >> 2, y >> 2, z >> 2);
                tally.add(biome);
                image.setRGB(px, pz, mapColor(biome, surfaceY, seaLevel));
            }
        }
        int mid = size / 2;
        image.setRGB(mid, mid, 0xFF0000);

        Files.createDirectories(out.getParent());
        ImageIO.write(image, "png", out.toFile());
        return tally.summary();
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
        long mushroom;

        void add(Holder<Biome> biome) {
            samples++;
            if (biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN)) frozenOcean++;
            else if (biome.is(Biomes.COLD_OCEAN) || biome.is(Biomes.DEEP_COLD_OCEAN)) coldOcean++;
            else if (biome.is(BiomeTags.IS_OCEAN)) nonColdOcean++;
            else if (biome.is(Biomes.MUSHROOM_FIELDS)) mushroom++;
        }

        String summary() {
            return String.format("Ocean biomes %.1f%% (non-cold %.1f%%, cold %.1f%%, frozen %.1f%%), mushroom fields %.2f%%.",
                percentage(nonColdOcean + coldOcean + frozenOcean, samples),
                percentage(nonColdOcean, samples), percentage(coldOcean, samples),
                percentage(frozenOcean, samples), percentage(mushroom, samples));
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
