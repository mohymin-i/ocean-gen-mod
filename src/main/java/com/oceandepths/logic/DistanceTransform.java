package com.oceandepths.logic;

/**
 * Exact Euclidean distance transform on a square grid (Felzenszwalb and
 * Huttenlocher, "Distance Transforms of Sampled Functions"). Runs in time
 * linear in the number of cells: one pass down each column, then one along
 * each row, each taking the lower envelope of parabolas.
 *
 * /oceandepths map uses it to measure how far ocean is from land.
 */
public final class DistanceTransform {

    /** The value of a cell with no source cell anywhere in the grid (and the start value of non-source cells). */
    public static final double FAR = 1.0e20;

    private DistanceTransform() {
    }

    /**
     * For each cell of a {@code size} x {@code size} grid (row-major), the
     * squared distance in cells to the nearest cell where {@code source} is
     * true: 0 for source cells, and at least {@link #FAR} everywhere if there is
     * no source cell.
     */
    public static double[] squaredDistances(boolean[] source, int size) {
        if (source.length != size * size) {
            throw new IllegalArgumentException("grid has " + source.length + " cells, expected " + size + " x " + size);
        }
        double[] squared = new double[size * size];
        for (int i = 0; i < squared.length; i++) {
            squared[i] = source[i] ? 0.0 : FAR;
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
        return squared;
    }

    /**
     * One pass: d[q] = min over p of (q - p)^2 + f[p]. {@code v} holds the
     * parabolas of the lower envelope and {@code z} the boundaries between them.
     */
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
}
