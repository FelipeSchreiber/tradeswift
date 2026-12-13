package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import java.util.List;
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
        assertEquals(50, a.evaluations());
        assertTrue(java.util.Arrays.stream(a.weights()).allMatch(x -> x >= 0));
        assertEquals(1, java.util.Arrays.stream(a.weights()).sum(), 1e-12);
    }
    @Test void dirichletSearchMatchesNumpyPcg64Reference() {
        double[][] returns = {{.01,.02},{-.01,.01},{.02,-.01},{0,.03}};
        var result = PortfolioOptimizer.optimize(returns, "sharpe", "higher", "random_search", 42, 50);
        assertArrayEquals(new double[]{.04440664761639673,.9555933523836033}, result.weights(), 1e-12);
        assertEquals(76.93168700663112, result.metrics().get("sharpe"), 1e-10);
        assertEquals(50, result.evaluations());
    }
    @Test void analyticalCandidatesNormalizeCovarianceSolutionsBeforeSimplexProjection() {
        double[][] returns = {{.01,.03},{-.02,.01},{.04,-.01},{0,.02},{-.01,.04},{.02,0}};
        var minVariance = PortfolioOptimizer.optimize(returns, "sharpe", "higher", "min_variance", 7, 50);
        assertArrayEquals(new double[]{.4563591022443891,.543640897755611}, minVariance.weights(), 2e-6);
        var maxSharpe = PortfolioOptimizer.optimize(returns, "sharpe", "higher", "max_sharpe", 7, 50);
        assertArrayEquals(new double[]{.41648106904231624,.5835189309576838}, maxSharpe.weights(), 2e-6);
    }
    @Test void exposesCompletePythonEvaluationMetricBlock() {
        var m = PortfolioOptimizer.metrics(new double[]{.1, -.1, .2, -.2});
        assertEquals(4.0, m.get("n"));
        assertEquals(.2, m.get("best"), 1e-12);
        assertEquals(-.2, m.get("worst"), 1e-12);
        assertEquals(0.0, m.get("mean_daily"), 1e-12);
        assertEquals(Math.sqrt(.1 / 3), m.get("vol_daily"), 1e-12);
        assertEquals(1.0, m.get("omega"), 1e-12);
        assertEquals(0.0, m.get("skew"), 1e-12);
        assertEquals(-1.64, m.get("kurtosis"), 1e-12);
    }
    @Test void rejectsMalformedMatricesAndUnknownAlgorithms() {
        assertThrows(IllegalArgumentException.class, () -> PortfolioOptimizer.optimize(new double[][]{{.1}, {.2,.3}}, "sharpe", "higher", "equal_weight", 1, 10));
        assertThrows(IllegalArgumentException.class, () -> PortfolioOptimizer.optimize(new double[][]{{.1}}, "sharpe", "higher", "unknown", 1, 10));
    }
    @Test void supportsLocalAndPopulationOptimizers() {
        double[][] returns = {{.01,.02},{-.01,.01},{.02,-.01},{0,.03}};
        for (String algorithm : List.of("slsqp", "differential_evolution")) {
            var result = PortfolioOptimizer.optimize(returns, "ann_return", "higher", algorithm, 42, 50);
            assertTrue(result.evaluations() > 1);
            assertEquals(1.0, Arrays.stream(result.weights()).sum(), 1e-10);
            assertTrue(Arrays.stream(result.weights()).allMatch(w -> w >= 0));
            assertEquals(result.evaluations(), PortfolioOptimizer.optimize(returns, "ann_return", "higher", algorithm, 42, 50).evaluations());
        }
    }
    @Test void solvesLongOnlyRiskBudgets() {
        double[] weights = PortfolioOptimizer.calculateRiskBudgetWeights(new double[][]{{1, 0}, {0, 4}}, new double[]{.5, .5});
        assertEquals(2.0 / 3, weights[0], 1e-7);
        assertEquals(1.0 / 3, weights[1], 1e-7);
        assertThrows(IllegalArgumentException.class, () -> PortfolioOptimizer.calculateRiskBudgetWeights(
                new double[][]{{1}}, new double[]{}));
    }
}
