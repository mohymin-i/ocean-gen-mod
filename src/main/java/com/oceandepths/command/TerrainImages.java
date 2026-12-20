package com.oceandepths.command;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.RandomState;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * Terrain images for /oceandepths relief and /oceandepths section, computed from
 * the generator's noise (no chunks are generated, so no carvers, features or
 * surface blocks: just stone, water, lava and air).
 */
final class TerrainImages {

    private TerrainImages() {
    }

    /**
     * Top-down relief map: the highest solid block of each sampled column,
     * coloured by water depth below sea level and by elevation above it, with
     * hill shading so undersea slopes and ridges are visible.
     */
    static String renderRelief(ChunkGenerator generator, RandomState randomState, LevelHeightAccessor heights, int seaLevel,
                               BlockPos center, int radius, int scale, int size, Path out) throws Exception {
        int[][] floor = new int[size][size];
        IntStream.range(0, size).parallel().forEach(pz -> {
            for (int px = 0; px < size; px++) {
                int x = center.getX() - radius + px * scale;
                int z = center.getZ() - radius + pz * scale;
                floor[pz][px] = generator.getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, randomState);
            }
        });

        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        long land = 0;
        long lowLand = 0;
        long depthSum = 0;
        long waterColumns = 0;
        long shallowWater = 0;
        int highest = Integer.MIN_VALUE;
        for (int pz = 0; pz < size; pz++) {
            for (int px = 0; px < size; px++) {
                int h = floor[pz][px];
                if (h >= seaLevel) {
                    land++;
                    if (h <= seaLevel + 3) {
                        lowLand++;
                    }
                } else {
                    waterColumns++;
                    depthSum += seaLevel - h;
                    if (h >= seaLevel - 3) {
                        shallowWater++;
                    }
                }
                highest = Math.max(highest, h);
                // Light from the north-west: slopes facing it are lighter.
                int west = floor[pz][Math.max(0, px - 1)];
                int east = floor[pz][Math.min(size - 1, px + 1)];
                int north = floor[Math.max(0, pz - 1)][px];
                int south = floor[Math.min(size - 1, pz + 1)][px];
                double slope = ((west - east) + (north - south)) / (2.0 * scale);
                double shade = clamp(1.0 + 0.9 * slope, 0.55, 1.45);
                image.setRGB(px, pz, shade(heightColor(h, seaLevel), shade));
            }
        }
        int mid = size / 2;
        image.setRGB(mid, mid, 0xFF0000);

        Files.createDirectories(out.getParent());
        ImageIO.write(image, "png", out.toFile());
        long samples = (long) size * size;
        return String.format(Locale.ROOT, "Land %.1f%% (%.1f%% of it within 3 blocks of sea level), mean water depth %.0f blocks "
                + "(%.1f%% of water 3 or fewer deep), highest point y=%d.",
            100.0 * land / samples, land == 0 ? 0.0 : 100.0 * lowLand / land,
            waterColumns == 0 ? 0.0 : (double) depthSum / waterColumns,
            waterColumns == 0 ? 0.0 : 100.0 * shallowWater / waterColumns, highest);
    }

    /**
     * Vertical cross-section through the centre along one axis, one pixel per
     * block vertically. Shows whether land is solid down to the sea floor.
     * Returns a summary that counts undercut columns: solid ground above sea
     * level with sea water directly underneath it.
     */
    static String renderSection(ChunkGenerator generator, RandomState randomState, LevelHeightAccessor heights, int seaLevel,
                                BlockPos center, int halfLength, int scale, Direction.Axis axis, Path out) throws Exception {
        int width = (2 * halfLength) / scale;
        int minY = heights.getMinY();
        int maxY = heights.getMaxY();
        int imageHeight = maxY - minY + 1;
        NoiseColumn[] columns = new NoiseColumn[width];
        IntStream.range(0, width).parallel().forEach(i -> {
            int offset = -halfLength + i * scale;
            int x = axis == Direction.Axis.X ? center.getX() + offset : center.getX();
            int z = axis == Direction.Axis.Z ? center.getZ() + offset : center.getZ();
            columns[i] = generator.getBaseColumn(x, z, heights, randomState);
        });

        BufferedImage image = new BufferedImage(width, imageHeight, BufferedImage.TYPE_INT_RGB);
        int undercut = 0;
        for (int i = 0; i < width; i++) {
            NoiseColumn column = columns[i];
            boolean solidAbove = false;
            boolean counted = false;
            for (int y = maxY; y >= minY; y--) {
                BlockState state = column.getBlock(y);
                int color;
                if (column.isSolid(y)) {
                    color = y >= seaLevel ? 0x8A7F70 : 0x6E6A66;
                    if (y >= seaLevel) {
                        solidAbove = true;
                    }
                } else if (state.is(Blocks.WATER)) {
                    color = y <= seaLevel ? 0x2E62B8 : 0x5B8FE0;
                    if (solidAbove && !counted && y >= seaLevel - 8) {
                        undercut++;
                        counted = true;
                    }
                } else if (state.is(Blocks.LAVA)) {
                    color = 0xE0601A;
                } else {
                    color = y > seaLevel ? 0xCFE6F5 : 0x202020;
                }
                image.setRGB(i, maxY - y, color);
            }
        }
        // Sea level guide.
        for (int i = 0; i < width; i += 4) {
            image.setRGB(i, maxY - seaLevel, 0xFFFFFF);
        }

        Files.createDirectories(out.getParent());
        ImageIO.write(image, "png", out.toFile());
        return String.format(Locale.ROOT, "%d of %d columns have land above sea level with sea water right under it.", undercut, width);
    }

    /** Hypsometric tint: blues by water depth, then green, tan, brown, grey and white by elevation. */
    private static int heightColor(int y, int seaLevel) {
        if (y < seaLevel) {
            double depth = clamp((seaLevel - y) / 45.0, 0.0, 1.0);
            return lerp(0x7FC8E8, 0x0B2A63, depth);
        }
        int e = y - seaLevel;
        if (e < 4) return 0xD8CC8E;
        if (e < 30) return lerp(0x5FA84A, 0x9DB25A, e / 30.0);
        if (e < 80) return lerp(0x9DB25A, 0xA0784A, (e - 30) / 50.0);
        if (e < 140) return lerp(0xA0784A, 0x8A8A8A, (e - 80) / 60.0);
        return lerp(0x8A8A8A, 0xF4F4F4, clamp((e - 140) / 60.0, 0.0, 1.0));
    }

    private static int lerp(int from, int to, double t) {
        int r = (int) Math.round(((from >> 16) & 0xFF) + t * (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)));
        int g = (int) Math.round(((from >> 8) & 0xFF) + t * (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)));
        int b = (int) Math.round((from & 0xFF) + t * ((to & 0xFF) - (from & 0xFF)));
        return (r << 16) | (g << 8) | b;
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
