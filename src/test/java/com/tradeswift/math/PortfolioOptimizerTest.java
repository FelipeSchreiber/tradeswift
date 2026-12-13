package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PortfolioOptimizerTest {
    @Test void simplexProjectionIsLongOnlyAndFullyInvested() {
        double[] w = PortfolioOptimizer.projectSimplex(new double[]{-.2, .4, 1.1});
        assertArrayEquals(new double[]{0, .15, .85}, w, 1e-12);
    }
    @Test void equalWeightBaselineAndMetricsAreDeterministic() {
        double[][] r = {{.01, .02}, {-.01, .01}, {.02, -.01}, {.00, .03}};
        var result = PortfolioOptimizer.optimize(r, "sharpe", "higher", "equal_weight", 7, 100);
        assertEquals(1, result.weights()[0] + result.weights()[1], 1e-12);
        assertEquals(.5, result.weights()[0], 1e-12);
        assertEquals(1, result.evaluations());
        assertTrue(Double.isFinite(result.metrics().get("sharpe")));
    }
    @Test void randomSearchIsSeededAndRespectsSimplex() {
        double[][] r = {{.01, .02}, {-.01, .01}, {.02, -.01}, {.00, .03}};
        var a = PortfolioOptimizer.optimize(r, "ann_return", "higher", "random_search", 42, 50);
        var b = PortfolioOptimizer.optimize(r, "ann_return", "higher", "random_search", 42, 50);
        assertArrayEquals(a.weights(), b.weights(), 0);
        assertEquals(51, a.evaluations());
        assertTrue(java.util.Arrays.stream(a.weights()).allMatch(x -> x >= 0));
        assertEquals(1, java.util.Arrays.stream(a.weights()).sum(), 1e-12);
    }
    @Test void rejectsMalformedMatricesAndUnknownAlgorithms() {
        assertThrows(IllegalArgumentException.class, () -> PortfolioOptimizer.optimize(new double[][]{{.1}, {.2,.3}}, "sharpe", "higher", "equal_weight", 1, 10));
        assertThrows(IllegalArgumentException.class, () -> PortfolioOptimizer.optimize(new double[][]{{.1}}, "sharpe", "higher", "slsqp", 1, 10));
    }
}
