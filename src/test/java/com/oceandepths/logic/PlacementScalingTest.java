package com.oceandepths.logic;

import com.oceandepths.logic.PlacementScaling.Grid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementScalingTest {

    /** Vanilla 26.4 random-spread grids in the overworld: spacing and separation in chunks. */
    private static final int[][] VANILLA_GRIDS = {
        {34, 8},  // villages
        {32, 8},  // desert pyramids, igloos, jungle temples, swamp huts, pillager outposts
        {32, 5},  // ocean monuments
        {80, 20}, // woodland mansions
        {40, 15}, // ruined portals
        {24, 4},  // shipwrecks
        {20, 8},  // ocean ruins
        {24, 8},  // ancient cities
        {34, 8},  // trail ruins
        {34, 12}, // trial chambers
    };

    private static final double[] MULTIPLIERS = {0.4, 2.0, 4.0};

    @Test
    void villagesDoubleAsSpacing34Becomes24() {
        assertEquals(new Grid(24, 6, 1.0F), PlacementScaling.rescale(new Grid(34, 8, 1.0F), 2.0));
    }

    @Test
    void monumentsAtPointFourSpreadTo51() {
        assertEquals(new Grid(51, 8, 1.0F), PlacementScaling.rescale(new Grid(32, 5, 1.0F), 0.4));
    }

    @Test
    void oceanRuinsQuadrupleAsSpacingHalves() {
        assertEquals(new Grid(10, 4, 1.0F), PlacementScaling.rescale(new Grid(20, 8, 1.0F), 4.0));
    }

    @Test
    void perChunkPlacementsScaleTheirFrequency() {
        // Buried treasure and mineshafts: one candidate per chunk.
        assertEquals(new Grid(1, 0, 0.02F), PlacementScaling.rescale(new Grid(1, 0, 0.01F), 2.0));
        assertEquals(new Grid(1, 0, 0.008F), PlacementScaling.rescale(new Grid(1, 0, 0.004F), 2.0));
    }

    @Test
    void frequencyIsCappedAtOne() {
        assertEquals(1.0F, PlacementScaling.rescale(new Grid(1, 0, 0.6F), 2.0).frequency());
    }

    @Test
    void multiplierOneKeepsTheGrid() {
        for (int[] grid : VANILLA_GRIDS) {
            Grid vanilla = new Grid(grid[0], grid[1], 1.0F);
            assertEquals(vanilla, PlacementScaling.rescale(vanilla, 1.0));
        }
    }

    @Test
    void densityPerAreaMatchesTheMultiplierWithinFivePercent() {
        for (int[] grid : VANILLA_GRIDS) {
            for (double multiplier : MULTIPLIERS) {
                Grid scaled = PlacementScaling.rescale(new Grid(grid[0], grid[1], 1.0F), multiplier);
                double ratio = Math.pow((double) grid[0] / scaled.spacing(), 2);
                assertEquals(multiplier, ratio, multiplier * 0.05,
                    "spacing " + grid[0] + " x" + multiplier + " became " + scaled.spacing());
            }
        }
    }

    @Test
    void scaledGridsStayValid() {
        // RandomSpreadStructurePlacement needs separation < spacing; tiny grids must not collapse.
        for (int spacing = 2; spacing <= 128; spacing++) {
            for (int separation = 0; separation < spacing; separation++) {
                for (double multiplier : new double[] {0.25, 0.4, 2.0, 4.0, 16.0, 100.0}) {
                    Grid scaled = PlacementScaling.rescale(new Grid(spacing, separation, 1.0F), multiplier);
                    assertTrue(scaled.spacing() >= 2, "spacing " + scaled.spacing());
                    assertTrue(scaled.separation() >= 0 && scaled.separation() < scaled.spacing(),
                        spacing + "/" + separation + " x" + multiplier + " gave " + scaled);
                }
            }
        }
    }

    @Test
    void exclusionZoneShrinksWithTheOtherGrid() {
        // Pillager outposts keep 10 chunks from village grid points; villages double, so 10 / sqrt(2) = 7.
        assertEquals(7, PlacementScaling.exclusionChunks(10, 2.0));
        assertEquals(10, PlacementScaling.exclusionChunks(10, 1.0));
        assertEquals(1, PlacementScaling.exclusionChunks(1, 100.0));
    }

    @Test
    void searchRadiusReachesTheMinimumDistance() {
        // Buried treasure maps: vanilla searches 50 cells of a 1-chunk grid, Continents at least 200 chunks.
        assertEquals(200, PlacementScaling.searchRadius(50, 1, 200));
        // Villages: 100 cells of 24 chunks already reach far past 200 chunks.
        assertEquals(100, PlacementScaling.searchRadius(100, 24, 200));
        // Rounds up so the search never falls short.
        assertEquals(29, PlacementScaling.searchRadius(1, 7, 200));
    }
}
