package com.oceandepths.command;

import com.oceandepths.OceanDepths;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

/** {@code /oceandepths sample}: prints the distribution of a density function. */
final class SampleCommand {

    static final int DEFAULT_SAMPLE_RADIUS = 8192;
    static final int DEFAULT_SAMPLE_STEP = 32;
    private static final int MAX_SAMPLES = 4_000_000;

    private SampleCommand() {
    }

    static int runSample(CommandSourceStack source, Identifier id, int radius, int step) {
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
}
