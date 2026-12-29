package com.oceandepths.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Direction;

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

    private static final int MAX_MAP_RADIUS = 65536;

    private OceanDepthsCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("oceandepths")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .then(Commands.literal("stats")
                    .executes(ctx -> StatsCommand.runStats(ctx.getSource(), StatsCommand.DEFAULT_STATS_RADIUS))
                    .then(Commands.literal("stop")
                        .executes(ctx -> StatsCommand.stopStats(ctx.getSource())))
                    .then(Commands.argument("chunk_radius", IntegerArgument.integer(1, StatsCommand.MAX_STATS_RADIUS))
                        .executes(ctx -> StatsCommand.runStats(ctx.getSource(), IntegerArgument.getInteger(ctx, "chunk_radius")))))
                .then(Commands.literal("map")
                    .executes(ctx -> MapCommand.runMap(ctx.getSource(), MapCommand.DEFAULT_MAP_RADIUS, MapCommand.DEFAULT_MAP_SCALE))
                    .then(Commands.argument("block_radius", IntegerArgument.integer(256, MAX_MAP_RADIUS))
                        .executes(ctx -> MapCommand.runMap(ctx.getSource(), IntegerArgument.getInteger(ctx, "block_radius"), MapCommand.DEFAULT_MAP_SCALE))
                        .then(Commands.argument("blocks_per_pixel", IntegerArgument.integer(4, 512))
                            .executes(ctx -> MapCommand.runMap(ctx.getSource(),
                                IntegerArgument.getInteger(ctx, "block_radius"),
                                IntegerArgument.getInteger(ctx, "blocks_per_pixel"))))))
                .then(Commands.literal("relief")
                    .executes(ctx -> TerrainCommands.runRelief(ctx.getSource(), TerrainCommands.DEFAULT_RELIEF_RADIUS, TerrainCommands.DEFAULT_RELIEF_SCALE))
                    .then(Commands.argument("block_radius", IntegerArgument.integer(64, MAX_MAP_RADIUS))
                        .executes(ctx -> TerrainCommands.runRelief(ctx.getSource(), IntegerArgument.getInteger(ctx, "block_radius"), TerrainCommands.DEFAULT_RELIEF_SCALE))
                        .then(Commands.argument("blocks_per_pixel", IntegerArgument.integer(1, 512))
                            .executes(ctx -> TerrainCommands.runRelief(ctx.getSource(),
                                IntegerArgument.getInteger(ctx, "block_radius"),
                                IntegerArgument.getInteger(ctx, "blocks_per_pixel"))))))
                .then(Commands.literal("section")
                    .executes(ctx -> TerrainCommands.runSection(ctx.getSource(), TerrainCommands.DEFAULT_SECTION_HALF_LENGTH, 1, Direction.Axis.X))
                    .then(Commands.argument("half_length", IntegerArgument.integer(16, MAX_MAP_RADIUS))
                        .executes(ctx -> TerrainCommands.runSection(ctx.getSource(), IntegerArgument.getInteger(ctx, "half_length"), 1, Direction.Axis.X))
                        .then(Commands.argument("blocks_per_pixel", IntegerArgument.integer(1, 64))
                            .executes(ctx -> TerrainCommands.runSection(ctx.getSource(),
                                IntegerArgument.getInteger(ctx, "half_length"),
                                IntegerArgument.getInteger(ctx, "blocks_per_pixel"), Direction.Axis.X))
                            .then(Commands.literal("north_south")
                                .executes(ctx -> TerrainCommands.runSection(ctx.getSource(),
                                    IntegerArgument.getInteger(ctx, "half_length"),
                                    IntegerArgument.getInteger(ctx, "blocks_per_pixel"), Direction.Axis.Z))))))
                .then(Commands.literal("structures")
                    .then(Commands.argument("structure", IdentifierArgument.id())
                        .executes(ctx -> StructuresCommand.runStructures(ctx.getSource(), IdentifierArgument.getId(ctx, "structure"), StructuresCommand.DEFAULT_STRUCTURE_RADIUS))
                        .then(Commands.argument("block_radius", IntegerArgument.integer(256, MAX_MAP_RADIUS))
                            .executes(ctx -> StructuresCommand.runStructures(ctx.getSource(), IdentifierArgument.getId(ctx, "structure"),
                                IntegerArgument.getInteger(ctx, "block_radius"))))))
                .then(Commands.literal("sample")
                    .then(Commands.argument("density_function", IdentifierArgument.id())
                        .executes(ctx -> SampleCommand.runSample(ctx.getSource(), IdentifierArgument.getId(ctx, "density_function"),
                            SampleCommand.DEFAULT_SAMPLE_RADIUS, SampleCommand.DEFAULT_SAMPLE_STEP))
                        .then(Commands.argument("block_radius", IntegerArgument.integer(16, MAX_MAP_RADIUS))
                            .executes(ctx -> SampleCommand.runSample(ctx.getSource(), IdentifierArgument.getId(ctx, "density_function"),
                                IntegerArgument.getInteger(ctx, "block_radius"), SampleCommand.DEFAULT_SAMPLE_STEP))
                            .then(Commands.argument("step", IntegerArgument.integer(1, 4096))
                                .executes(ctx -> SampleCommand.runSample(ctx.getSource(), IdentifierArgument.getId(ctx, "density_function"),
                                    IntegerArgument.getInteger(ctx, "block_radius"),
                                    IntegerArgument.getInteger(ctx, "step")))))))
        );
    }

    /** Called once at mod initialization. */
    public static void registerEvents() {
        StatsCommand.registerEvents();
    }
}
