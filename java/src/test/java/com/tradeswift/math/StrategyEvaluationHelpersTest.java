package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class StrategyEvaluationHelpersTest {
    @Test void reusableMetricHelpersMatchThePythonDefinitions() {
        double[] returns = {.1, -.05, .02, -.03};
        double[] equity = {1.1, 1.045, 1.0659, 1.033923};
        assertArrayEquals(equity, StrategyEvaluation.equityCurve(returns), 1e-14);
        assertArrayEquals(new double[]{0, -.05, -.031, -.06007}, StrategyEvaluation.drawdownSeries(returns), 1e-14);
        assertEquals(.033923, StrategyEvaluation.totalReturn(returns), 1e-14);
        assertEquals(-.047, StrategyEvaluation.valueAtRisk(returns), 1e-14);
        assertEquals(-.05, StrategyEvaluation.conditionalValueAtRisk(returns), 1e-14);
        assertEquals(-.05, StrategyEvaluation.worstReturn(returns), 1e-14);
        assertEquals(.5, StrategyEvaluation.hitRatio(returns), 1e-14);
        assertEquals(1.5, StrategyEvaluation.omegaRatio(returns, 0), 1e-14);
        assertEquals(4, StrategyEvaluation.computeMetrics(returns).get("n"));
        assertNull(StrategyEvaluation.computeMetrics(new double[0]));
    }

    @Test void rangePeriodAndDrawdownEpisodeHelpersAreReusable() {
        var dates = List.of(LocalDate.parse("2024-12-31"), LocalDate.parse("2025-01-01"),
                LocalDate.parse("2024-12-30"));
        double[] returns = {.1, .2, -.05};
        assertEquals(.32, ((Number) StrategyEvaluation.metricsForRange(dates, returns,
                LocalDate.parse("2024-12-31"), LocalDate.parse("2025-01-01"), 252).get("total_return")).doubleValue(), 1e-14);
        var periods = StrategyEvaluation.metricsByPeriod(dates, returns, 252, "year");
        assertEquals("2024", periods.get(0).get("period"));
        assertEquals(2, ((java.util.Map<?, ?>) periods.get(0).get("metrics")).get("n"));
        assertEquals("Total", periods.get(2).get("period"));
        var episodes = StrategyEvaluation.drawdownEpisodes(new double[]{1, .9, .95, 1, .9},
                List.of(LocalDate.parse("2025-01-01"), LocalDate.parse("2025-01-02"),
                        LocalDate.parse("2025-01-03"), LocalDate.parse("2025-01-04"),
                        LocalDate.parse("2025-01-05")), 10);
        assertEquals(2, episodes.get(0).size());
        assertEquals(2, episodes.get(0).get(0).get("duration_days"));
    }
}
