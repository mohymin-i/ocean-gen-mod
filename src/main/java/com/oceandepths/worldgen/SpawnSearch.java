package com.oceandepths.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.levelgen.SpawnTargetPoint;
import net.minecraft.world.level.levelgen.densityfunction.DensitySamplerSet;

import java.util.List;
import java.util.Optional;

/**
 * Wider search for a land spawn point.
 *
 * Vanilla only looks for a point matching the noise settings' spawn_target
 * (inland, not on a river) within 2048 blocks of the origin. With oceans
 * thousands of blocks wide the origin is often far out at sea, and vanilla
 * would then spawn the player in open water. When the vanilla result is
 * unsuitable, this searches outward in rings 256 blocks apart, up to 16384
 * blocks, and returns the first suitable point it finds.
 *
 * Only Continents worlds use this (see NoiseBasedChunkGeneratorMixin). Other
 * world types keep vanilla's spawn.
 */
public final class SpawnSearch {

    private static final int VANILLA_RADIUS = 2048;
    private static final int MAX_RADIUS = 16384;
    private static final int RING_STEP = 256;

    private SpawnSearch() {
    }

    public static Optional<BlockPos> findIfVanillaFailed(List<SpawnTargetPoint> targets, DensitySamplerSet samplers, BlockPos vanillaResult) {
        if (targets.isEmpty() || isSuitable(targets, samplers, vanillaResult.getX(), vanillaResult.getZ())) {
            return Optional.empty();
        }
        for (int radius = VANILLA_RADIUS + RING_STEP; radius <= MAX_RADIUS; radius += RING_STEP) {
            double angleStep = (double) RING_STEP / radius;
            for (double angle = 0.0; angle < Math.PI * 2.0; angle += angleStep) {
                int x = (int) Math.round(Math.sin(angle) * radius);
                int z = (int) Math.round(Math.cos(angle) * radius);
                if (isSuitable(targets, samplers, x, z)) {
                    return Optional.of(new BlockPos(x, 0, z));
                }
            }
        }
        return Optional.empty();
    }

    /** A point is suitable when it lies inside every range of at least one spawn target (zero fitness penalty). */
    private static boolean isSuitable(List<SpawnTargetPoint> targets, DensitySamplerSet samplers, int x, int z) {
        int quartX = QuartPos.toBlock(QuartPos.fromBlock(x));
        int quartZ = QuartPos.toBlock(QuartPos.fromBlock(z));
        for (SpawnTargetPoint target : targets) {
            if (target.sampleFitness(samplers, quartX, 0, quartZ) == 0L) {
                return true;
            }
        }
        return false;
    }
}
