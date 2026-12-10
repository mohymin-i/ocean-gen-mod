package com.oceandepths.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Climate;

import java.util.List;
import java.util.Optional;

/**
 * Wider search for a land spawn point.
 *
 * Vanilla only looks for a spawn climate (inland, not on a river) within
 * 2048 blocks of the origin. With oceans thousands of blocks wide the origin is
 * often far out at sea, and vanilla would then spawn the player in open water.
 * When the vanilla result is unsuitable, this searches outward in rings up to
 * 16384 blocks and returns the nearest suitable point.
 *
 * In vanilla world types the 2048-block search essentially always succeeds,
 * so this does not change where they spawn.
 */
public final class SpawnSearch {

    private static final int VANILLA_RADIUS = 2048;
    private static final int MAX_RADIUS = 16384;
    private static final int RING_STEP = 256;

    private SpawnSearch() {
    }

    public static Optional<BlockPos> findIfVanillaFailed(List<Climate.ParameterPoint> targets, Climate.Sampler sampler, BlockPos vanillaResult) {
        if (targets.isEmpty() || isSuitable(targets, sampler, vanillaResult.getX(), vanillaResult.getZ())) {
            return Optional.empty();
        }
        for (int radius = VANILLA_RADIUS + RING_STEP; radius <= MAX_RADIUS; radius += RING_STEP) {
            double angleStep = (double) RING_STEP / radius;
            for (double angle = 0.0; angle < Math.PI * 2.0; angle += angleStep) {
                int x = (int) Math.round(Math.sin(angle) * radius);
                int z = (int) Math.round(Math.cos(angle) * radius);
                if (isSuitable(targets, sampler, x, z)) {
                    return Optional.of(new BlockPos(x, 0, z));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isSuitable(List<Climate.ParameterPoint> targets, Climate.Sampler sampler, int x, int z) {
        Climate.TargetPoint point = sampler.sample(QuartPos.fromBlock(x), 0, QuartPos.fromBlock(z));
        for (Climate.ParameterPoint target : targets) {
            if (contains(target.temperature(), point.temperature())
                && contains(target.humidity(), point.humidity())
                && contains(target.continentalness(), point.continentalness())
                && contains(target.erosion(), point.erosion())
                && contains(target.weirdness(), point.weirdness())) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(Climate.Parameter parameter, long value) {
        return value >= parameter.min() && value <= parameter.max();
    }
}
