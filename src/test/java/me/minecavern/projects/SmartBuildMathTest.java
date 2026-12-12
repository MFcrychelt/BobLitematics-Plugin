package me.minecavern.projects;

import me.minecavern.projects.model.BlueprintGrid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SmartBuildMathTest {

    @Test
    void comboMultiplierMatchesFormulaAndHardCap() {
        assertEquals(1.00, BlueprintGrid.calculateComboMultiplier(0), 1e-6);
        assertEquals(1.00, BlueprintGrid.calculateComboMultiplier(4), 1e-6);
        assertEquals(1.02, BlueprintGrid.calculateComboMultiplier(5), 1e-6);
        assertEquals(1.20, BlueprintGrid.calculateComboMultiplier(50), 1e-6);
        assertEquals(1.50, BlueprintGrid.calculateComboMultiplier(125), 1e-6);
        assertEquals(1.50, BlueprintGrid.calculateComboMultiplier(500), 1e-6);
    }

    @Test
    void complexityAndHeightMultipliersAndPointCap() {
        assertEquals(1.0, BlueprintGrid.calculateComplexityByName("STONE_BRICKS"), 1e-6);
        assertEquals(1.5, BlueprintGrid.calculateComplexityByName("OAK_STAIRS"), 1e-6);
        assertEquals(2.5, BlueprintGrid.calculateComplexityByName("REPEATER"), 1e-6);

        assertEquals(1.0, BlueprintGrid.calculateHeightBonus(70, 64), 1e-6);
        assertEquals(1.2, BlueprintGrid.calculateHeightBonus(84, 64), 1e-6);
        assertEquals(1.4, BlueprintGrid.calculateHeightBonus(104, 64), 1e-6);

        // Жёсткий потолок = 6 очков за 1 блок даже при максимальных множителях
        int maxPts = BlueprintGrid.calculateBlockPoints(2.5, 1.4, 1.5, 1.15);
        assertEquals(6, maxPts);
        assertEquals(1, BlueprintGrid.calculateBlockPoints(1.0, 1.0, 1.0, 1.0));
    }

    @Test
    void coordPackingRoundTripsNegativeAndPositiveCoords() {
        int[][] samples = {{0, 0, 0}, {12345, 64, -98765}, {-300000, -64, 300000}, {42, 319, -1}};
        for (int[] c : samples) {
            long packed = BlueprintGrid.packCoord(c[0], c[1], c[2]);
            assertEquals(c[0], BlueprintGrid.unpackX(packed));
            assertEquals(c[1], BlueprintGrid.unpackY(packed));
            assertEquals(c[2], BlueprintGrid.unpackZ(packed));
        }
    }
}
