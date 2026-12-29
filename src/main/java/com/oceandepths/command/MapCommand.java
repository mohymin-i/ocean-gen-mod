package com.oceandepths.command;

import com.oceandepths.OceanDepths;
import com.oceandepths.logic.DistanceTransform;
import net.minecraft.commands.CommandSourceStack;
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
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.storage.LevelResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

/** {@code /oceandepths map}: renders a biome map from the generator noise. */
final class MapCommand {

    static final int DEFAULT_MAP_RADIUS = 8192;
    static final int DEFAULT_MAP_SCALE = 32;

    private MapCommand() {
    }

    static int runMap(CommandSourceStack source, int radius, int scale) {
        ServerLevel level = source.getLevel();
        MinecraftServer server = source.getServer();
        int size = (2 * radius) / scale;
        if (size > CommandSupport.MAX_IMAGE_PIXELS) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "Map would be %dx%d pixels; the limit is %d. Use a larger blocks_per_pixel.", size, size, CommandSupport.MAX_IMAGE_PIXELS)));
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
        String worldType = CommandSupport.worldTypeName(level);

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
        boolean[] land = new boolean[ocean.length];
        boolean anyLand = false;
        boolean anyOcean = false;
        for (int i = 0; i < ocean.length; i++) {
            land[i] = !ocean[i];
            anyLand |= land[i];
            anyOcean |= ocean[i];
        }
        if (!anyLand || !anyOcean) {
            return "";
        }
        double[] squared = DistanceTransform.squaredDistances(land, size);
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

    private static int shade(int rgb, double factor) {
        int r = (int) Math.min(255, ((rgb >> 16) & 0xFF) * factor);
        int g = (int) Math.min(255, ((rgb >> 8) & 0xFF) * factor);
        int b = (int) Math.min(255, (rgb & 0xFF) * factor);
        return (r << 16) | (g << 8) | b;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
