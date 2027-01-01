package com.nstut.endless.neoforge;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;

class C2TerrainTest {
    @Test void onlyMatchingTerrainMayAcknowledgeTheServerLayout() {
        EndlessNeoForge.requireTerrainMatch(null, -192, 448);
        EndlessNeoForge.requireTerrainMatch(new int[]{-192, 448}, -192, 448);
        for (int[] local : new int[][]{{-64, 320}, {-128, 384}, {-192, 384}, {-128, 448}, {-128, 512}}) {
            assertThrows(IllegalStateException.class, () -> EndlessNeoForge.requireTerrainMatch(local, -192, 448));
        }
    }
}
