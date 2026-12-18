package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tradeswift.domain.StrategyPortfolio;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StrategyAllocationTest {
    private static StrategyPortfolio.Strategy strategy(String name, String... dateReturnPairs) {
        var rows = new java.util.ArrayList<Map<String, Object>>();
        for (int i = 0; i < dateReturnPairs.length; i += 2) {
            var row = new LinkedHashMap<String, Object>(); row.put("date", dateReturnPairs[i]); row.put("returns", Double.valueOf(dateReturnPairs[i + 1])); rows.add(row);
        }
        var portfolio = new StrategyPortfolio.Portfolio(name, rows, Map.of());
        return new StrategyPortfolio.Strategy(name, "TEST", "test", portfolio, Map.of(), List.of());
    }

    @Test void alignsCommonDatesAndComputesLongOnlyAllocationWeights() {
        var strategies = List.of(
                strategy("A", "2025-01-01", "0.1", "2025-01-02", "0.0", "2025-01-03", "0.2"),
                strategy("B", "2025-01-02", "-0.1", "2025-01-03", "0.1", "2025-01-04", "0.0"));
        var matrix = StrategyAllocation.returnsMatrix(strategies);
        assertEquals(List.of("2025-01-02", "2025-01-03"), matrix.dates());
        assertEquals(List.of("A", "B"), matrix.names());
        var equal = StrategyAllocation.equalWeight(strategies);
        assertEquals(.5, equal.get("A"), 1e-14);
        var markowitz = StrategyAllocation.markowitz(strategies, 0, .001, 100);
        var parity = StrategyAllocation.riskParity(strategies);
        assertTrue(markowitz.get("A") > .95);
        assertEquals(.5, parity.get("A"), 1e-8);
        for (var weights : List.of(markowitz, parity)) {
            assertEquals(1.0, weights.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
            assertTrue(weights.values().stream().allMatch(weight -> weight >= 0));
        }
    }

    @Test void rejectsNoCommonCompleteDatesAndDuplicateDates() {
        assertThrows(IllegalArgumentException.class, () -> StrategyAllocation.returnsMatrix(List.of(
                strategy("A", "2025-01-01", "0.1"), strategy("B", "2025-01-02", "0.2"))));
        assertThrows(IllegalArgumentException.class, () -> StrategyAllocation.returnsMatrix(List.of(
                strategy("A", "2025-01-01", "0.1", "2025-01-01", "0.2"))));
    }

    @Test void dropsNaNRowsLikePandasDropnaWithoutDroppingOtherDates() {
        var matrix = StrategyAllocation.returnsMatrix(List.of(
                strategy("A", "2025-01-01", "NaN", "2025-01-02", "0.2"),
                strategy("B", "2025-01-01", "0.1", "2025-01-02", "0.1")));
        assertEquals(List.of("2025-01-02"), matrix.dates());
    }
    @Test void allocationDemoMatchesPython() throws Exception {
        var strategies = AllocationDemo.simulateStrategies(7, 756);
        assertEquals(3, strategies.size());
        assertEquals("SIMULATED", strategies.getFirst().asset());
        assertEquals(756, strategies.getFirst().portfolio().data().size());
        assertEquals("gbm", strategies.getFirst().params().get("id"));
        assertEquals(7L, strategies.getFirst().params().get("seed"));
        var fixture = java.nio.file.Path.of("tests/fixtures/allocation-demo.txt");
        assertEquals(java.nio.file.Files.readString(fixture), AllocationDemo.report(7, 756));
    }
}
