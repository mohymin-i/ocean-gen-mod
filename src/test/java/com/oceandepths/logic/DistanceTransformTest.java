package com.oceandepths.logic;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistanceTransformTest {

    @Test
    void singleSourceGivesSquaredEuclideanDistance() {
        int size = 7;
        boolean[] source = new boolean[size * size];
        source[3 * size + 2] = true; // x=2, z=3
        double[] squared = DistanceTransform.squaredDistances(source, size);
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                assertEquals((x - 2) * (x - 2) + (z - 3) * (z - 3), squared[z * size + x], 0.0, "x=" + x + " z=" + z);
            }
        }
    }

    @Test
    void sourceCellsAreZero() {
        boolean[] source = {true, false, false, true};
        double[] squared = DistanceTransform.squaredDistances(source, 2);
        assertArrayEquals(new double[] {0, 1, 1, 0}, squared, 0.0);
    }

    @Test
    void noSourceLeavesEveryCellFar() {
        double[] squared = DistanceTransform.squaredDistances(new boolean[16], 4);
        for (double value : squared) {
            assertTrue(value >= DistanceTransform.FAR);
        }
    }

    @Test
    void matchesBruteForceOnRandomGrids() {
        Random random = new Random(1234);
        for (int trial = 0; trial < 200; trial++) {
            int size = 1 + random.nextInt(40);
            double landChance = random.nextDouble() * 0.3; // includes very sparse land, like open ocean
            boolean[] source = new boolean[size * size];
            boolean any = false;
            for (int i = 0; i < source.length; i++) {
                source[i] = random.nextDouble() < landChance;
                any |= source[i];
            }
            if (!any) {
                source[random.nextInt(source.length)] = true;
            }
            assertArrayEquals(bruteForce(source, size), DistanceTransform.squaredDistances(source, size), 0.0,
                "trial " + trial + ", size " + size);
        }
    }

    @Test
    void rejectsAGridOfTheWrongSize() {
        assertThrows(IllegalArgumentException.class, () -> DistanceTransform.squaredDistances(new boolean[10], 3));
    }

    private static double[] bruteForce(boolean[] source, int size) {
        double[] result = new double[size * size];
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                double best = Double.POSITIVE_INFINITY;
                for (int sz = 0; sz < size; sz++) {
                    for (int sx = 0; sx < size; sx++) {
                        if (source[sz * size + sx]) {
                            best = Math.min(best, (x - sx) * (x - sx) + (z - sz) * (z - sz));
                        }
                    }
                }
                result[z * size + x] = best;
            }
        }
        return result;
    }
}
