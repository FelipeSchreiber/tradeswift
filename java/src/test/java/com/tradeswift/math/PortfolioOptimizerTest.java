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
        assertArrayEquals(new double[]{.4563591022443891,.543640897755611}, minVariance.weights(), 1e-12);
        var maxSharpe = PortfolioOptimizer.optimize(returns, "sharpe", "higher", "max_sharpe", 7, 50);
        assertArrayEquals(new double[]{.41648106904231624,.5835189309576838}, maxSharpe.weights(), 1e-12);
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
        assertArrayEquals(new double[]{.6665816473860343,.33341835261396563}, weights, 1e-7);
        assertArrayEquals(new double[]{.34850299747817803,.307955380115852,.3435416224059701},
                PortfolioOptimizer.calculateRiskBudgetWeights(
                    new double[][]{{1,.2,.1},{.2,2,.2},{.1,.2,3}}, new double[]{.2,.3,.5}), 1e-7);
        assertArrayEquals(new double[]{2.0/3,1.0/3},
                PortfolioOptimizer.riskParityWeights(new double[][]{{1,0},{0,4}}), 1e-7);
        assertThrows(IllegalArgumentException.class, () -> PortfolioOptimizer.calculateRiskBudgetWeights(
                new double[][]{{1}}, new double[]{}));
    }
    @Test void singularCovarianceUsesMoorePenroseWeights() {
        double[][] data = {{.01,.03,.03,0}, {-.02,.01,.01,0}, {.04,-.01,-.01,0},
                           {0,.02,.02,0}, {-.01,.04,.04,0}, {.02,0,0,0}};
        assertArrayEquals(new double[]{.4563591022443891,.2718204488778055,.2718204488778054,0},
                PortfolioOptimizer.optimize(data, "sharpe", "higher", "min_variance", 7, 50).weights(), 1e-12);
        assertArrayEquals(new double[]{.41648106904231635,.29175946547884185,.2917594654788418,0},
                PortfolioOptimizer.optimize(data, "sharpe", "higher", "max_sharpe", 7, 50).weights(), 1e-12);
    }

    @Test void differentialEvolutionMatchesScipy() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var file = new java.io.File("tests/fixtures/differential-evolution.json");
        for (var test : mapper.readTree(file)) {
            int n = test.get("assets").asInt();
            var rng = new LegacyNumpyRandom(43);
            double[][] data = new double[60][n];
            for (double[] row : data)
                for (int j = 0; j < n; j++) row[j] = .0005 + .01 * rng.normal();
            var result = PortfolioOptimizer.optimize(data, test.get("metric").asText(),
                    test.get("direction").asText(), "differential_evolution", test.get("seed").asLong(), 4000);
            assertEquals(test.get("n_eval").asInt(), result.evaluations(), "assets " + n);
            assertArrayEquals(mapper.treeToValue(test.get("weights"), double[].class), result.weights(), 1e-6);
            var history = test.get("history");
            assertEquals(history.size(), result.history().size());
            for (int i = 0; i < history.size(); i++) {
                assertEquals(history.get(i).get("n").asInt(), result.history().get(i).get("n"));
                assertEquals(history.get(i).get("value").asDouble(),
                        (double) result.history().get(i).get("value"), 1e-9);
            }
        }
    }
    @Test void slsqpMatchesScipyBestSoFarAtEveryEvaluation() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tests = mapper.readTree(new java.io.File("tests/fixtures/slsqp.json"));
        assertEquals(16, tests.size());
        for (var test : tests) {
            int n = test.get("assets").asInt();
            var rng = new LegacyNumpyRandom(43);
            double[][] data = new double[60][n];
            for (double[] row : data)
                for (int j = 0; j < n; j++) row[j] = .0005 + .01 * rng.normal();
            var result = PortfolioOptimizer.optimize(data, test.get("metric").asText(),
                    test.get("direction").asText(), "slsqp", test.get("seed").asLong(), 4000);
            assertEquals(test.get("n_eval").asInt(), result.evaluations(), test.get("metric") + " n=" + n);
            assertArrayEquals(mapper.treeToValue(test.get("weights"), double[].class), result.weights(), 1e-5);
            var history = test.get("history");
            double actual = 0, expected = 0;
            for (int i = 1, k = 0, l = 0; i <= result.evaluations(); i++) {
                if (k < result.history().size() && (int) result.history().get(k).get("n") == i)
                    actual = (double) result.history().get(k++).get("value");
                if (l < history.size() && history.get(l).get("n").asInt() == i)
                    expected = history.get(l++).get("value").asDouble();
                assertEquals(expected, actual, 1e-5);
            }
            assertEquals(expected, actual, 1e-9);
        }
    }
}
