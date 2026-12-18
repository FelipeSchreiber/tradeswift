package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class LogSpotSimulationTest {
    @Test
    void seededPathsMatchOriginalNumpySimulation() {
        double[][] expected = {
            {1.6863989535702288, 1.6863989535702288, 1.6863989535702288},
            {1.7171123322805397, 1.607317940207108, 1.7535063704564717},
            {1.7997424531213413, 1.4538499174598876, 1.6530171922790815},
            {1.8160139116637257, 1.4338621512539953, 1.657478716846627}
        };
        var result = LogSpotSimulation.evolveSeeded(5.4, .105, .05, .5, 3, 3, 42,
                true, (spot, time) -> .2);
        for (int i = 0; i < expected.length; i++) assertArrayEquals(expected[i], result.paths()[i], 1e-14);
        assertArrayEquals(expected[3], result.terminal(), 1e-14);
        var terminalOnly = LogSpotSimulation.evolveSeeded(5.4, .105, .05, .5, 3, 3, 42,
                false, (spot, time) -> .2);
        assertNull(terminalOnly.paths());
        assertArrayEquals(expected[3], terminalOnly.terminal(), 1e-14);
    }

    @Test
    void suppliedDrawsMatchOriginalLocalVolatilityPaths() {
        var shortSvi = new VolatilityModels.SviParams(.01, .12, -.3, 0, .1);
        var midSvi = new VolatilityModels.SviParams(.025, .15, -.2, .01, .12);
        var longSvi = new VolatilityModels.SviParams(.055, .18, -.15, .02, .15);
        var surface = new LocalVolSurface(List.of(
                new LocalVolSurface.Slice(.25, k -> VolatilityModels.sviTotalVariance(k, shortSvi)),
                new LocalVolSurface.Slice(1, k -> VolatilityModels.sviTotalVariance(k, midSvi)),
                new LocalVolSurface.Slice(2, k -> VolatilityModels.sviTotalVariance(k, longSvi))),
                5.4, .105, .05);
        double[][] draws = {{.2, -.4, .7}, {-.3, 1.1, -.8}, {.5, -.2, .3}};
        double[][] expected = {
            {1.6863989535702288, 1.6863989535702288, 1.6863989535702288},
            {1.7116699557957995, 1.6446310584805934, 1.7675357035584711},
            {1.6945665344103968, 1.757814670290049, 1.7019785078320213},
            {1.7301289989587207, 1.7538567488560959, 1.7261658570642517}
        };
        var result = LogSpotSimulation.evolve(5.4, .105, .05, .5, draws, true, surface::localVolFromSpot);
        assertArrayEquals(new double[]{0, 1.0 / 6, 1.0 / 3, .5}, result.timeGrid(), 1e-14);
        for (int i = 0; i < expected.length; i++) assertArrayEquals(expected[i], result.paths()[i], 1e-10);
        assertArrayEquals(expected[3], result.terminal(), 1e-10);
        var noPaths = LogSpotSimulation.evolve(5.4, .105, .05, .5, draws, false, surface::localVolFromSpot);
        assertNull(noPaths.paths());
        assertArrayEquals(expected[3], noPaths.terminal(), 1e-10);
        assertThrows(IllegalArgumentException.class,
                () -> LogSpotSimulation.evolve(5.4, .105, .05, .5,
                        new double[][]{{1, 2}, {3}}, false, surface::localVolFromSpot));
        assertArrayEquals(new double[]{1.7140620028864149, 1.7141028277154609, 1.7139803532283218},
                LogSpotSimulation.evolve(5.4, .105, .05, .5, draws, false, (s, t) -> 0).terminal(), 1e-14);
        assertArrayEquals(new double[]{-3.7196044655020444, -3.5154803202701124, -4.1278527559659075},
                LogSpotSimulation.evolve(5.4, .105, .05, .5, draws, false, (s, t) -> 10).terminal(), 1e-14);
    }
}
