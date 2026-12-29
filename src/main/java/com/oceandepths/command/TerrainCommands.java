package com.oceandepths.command;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.nio.file.Path;
import java.util.Locale;

/** {@code /oceandepths relief} and {@code section}: render the terrain shape from the generator noise. */
final class TerrainCommands {

    static final int DEFAULT_RELIEF_RADIUS = 2048;
    static final int DEFAULT_RELIEF_SCALE = 8;
    static final int DEFAULT_SECTION_HALF_LENGTH = 512;

    private TerrainCommands() {
    }

    static int runRelief(CommandSourceStack source, int radius, int scale) {
        int size = (2 * radius) / scale;
        if (size > CommandSupport.MAX_IMAGE_PIXELS) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "Relief map would be %dx%d pixels; the limit is %d. Use a larger blocks_per_pixel.", size, size, CommandSupport.MAX_IMAGE_PIXELS)));
            return 0;
        }
        if (size < 1) {
            source.sendFailure(Component.literal("Relief map would be less than one pixel wide. Use a smaller blocks_per_pixel."));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        Path out = CommandSupport.outputPath(source, String.format(Locale.ROOT, "relief_%d_%d_r%d.png", center.getX(), center.getZ(), radius));
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Rendering %dx%d relief map (%d blocks/pixel)...", size, size, scale)), false);
        return CommandSupport.renderInBackground(source, out, "Relief map", () -> TerrainImages.renderRelief(
            level.getChunkSource().getGenerator(), level.getChunkSource().randomState(), level, level.getSeaLevel(),
            center, radius, scale, size, out));
    }

    static int runSection(CommandSourceStack source, int halfLength, int scale, Direction.Axis axis) {
        int width = (2 * halfLength) / scale;
        if (width > 4 * CommandSupport.MAX_IMAGE_PIXELS) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "Section would be %d pixels wide; the limit is %d. Use a larger blocks_per_pixel.", width, 4 * CommandSupport.MAX_IMAGE_PIXELS)));
            return 0;
        }
        if (width < 1) {
            source.sendFailure(Component.literal("Section would be less than one pixel wide. Use a smaller blocks_per_pixel."));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        String direction = axis == Direction.Axis.X ? "ew" : "ns";
        Path out = CommandSupport.outputPath(source, String.format(Locale.ROOT, "section_%s_%d_%d_l%d.png", direction, center.getX(), center.getZ(), halfLength));
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Rendering %s cross-section, %d blocks each way (%d blocks/pixel)...",
            axis == Direction.Axis.X ? "east-west" : "north-south", halfLength, scale)), false);
        return CommandSupport.renderInBackground(source, out, "Section", () -> TerrainImages.renderSection(
            level.getChunkSource().getGenerator(), level.getChunkSource().randomState(), level, level.getSeaLevel(),
            center, halfLength, scale, axis, out));
    }
}
