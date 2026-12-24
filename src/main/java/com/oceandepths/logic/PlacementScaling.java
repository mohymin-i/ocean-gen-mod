package com.oceandepths.logic;

/**
 * The arithmetic behind ContinentsStructures, kept free of Minecraft types so
 * it can be unit-tested.
 *
 * Densities are per unit area. A grid placement holds one candidate per
 * spacing x spacing chunk cell, so k times the density needs a spacing (and
 * separation) divided by sqrt(k). Per-chunk placements (spacing 1, such as
 * mineshafts and buried treasure) scale their frequency instead.
 */
public final class PlacementScaling {

    /** The parts of a random-spread placement that set its density: grid cell size and minimum gap in chunks, and chance per candidate. */
    public record Grid(int spacing, int separation, float frequency) {
    }

    private PlacementScaling() {
    }

    /** The grid with {@code multiplier} times as many structures per area. */
    public static Grid rescale(Grid grid, double multiplier) {
        if (grid.spacing() > 1) {
            double linear = Math.sqrt(multiplier);
            int spacing = Math.max(2, (int) Math.round(grid.spacing() / linear));
            int separation = Math.min(spacing - 1, (int) Math.round(grid.separation() / linear));
            return new Grid(spacing, separation, grid.frequency());
        }
        return new Grid(grid.spacing(), grid.separation(), (float) Math.min(1.0, grid.frequency() * multiplier));
    }

    /**
     * An exclusion zone's radius in chunks, when the grid it keeps away from has
     * {@code otherSetMultiplier} times the density. It shrinks by the same
     * linear factor as that grid, so it rejects the same share of candidates.
     */
    public static int exclusionChunks(int chunkCount, double otherSetMultiplier) {
        return Math.max(1, (int) Math.round(chunkCount / Math.sqrt(otherSetMultiplier)));
    }

    /**
     * A structure search radius, in grid cells, that reaches at least
     * {@code minChunks} chunks on a grid of the given spacing, and never less
     * than the radius asked for.
     */
    public static int searchRadius(int requestedRadius, int spacing, int minChunks) {
        return Math.max(requestedRadius, Math.ceilDiv(minChunks, spacing));
    }
}
