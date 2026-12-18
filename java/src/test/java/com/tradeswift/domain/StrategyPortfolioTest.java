package com.tradeswift.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StrategyPortfolioTest {
    @TempDir Path temporaryDirectory;

    @Test void signalsHoldPositionAndForwardFillMissingPricesLikePandas() {
        List<Map<String, ?>> rows = List.of(
                row("d1", 100.0, 0.0), row("d2", 110.0, 1.0), row("d3", null, 0.0),
                row("d4", 121.0, -1.0), row("d5", 110.0, 0.0));
        var result = StrategyPortfolio.computeReturnsFromSignal(rows, "C", "signal");
        assertEquals(5, result.size());
        assertEquals(0.0, result.get(0).get("returns"));
        assertEquals(.1, (Double) result.get(1).get("returns"), 1e-12);
        assertEquals(0.0, result.get(2).get("returns"));
        assertEquals(-.1, (Double) result.get(3).get("returns"), 1e-12);
        assertEquals(1.0 / 11.0, (Double) result.get(4).get("returns"), 1e-12);
    }

    @Test void portfolioCumulativeReturnsSkipMissingRowsAndStrategyJsonRoundTrips() throws Exception {
        List<Map<String, Object>> data = List.of(point("d1", .1), point("d2", null), point("d3", .2));
        var portfolio = new StrategyPortfolio.Portfolio("p", data, Map.of("asset", "X"));
        var cumulative = portfolio.cumulativeReturns();
        assertEquals(.1, cumulative.get(0), 1e-12);
        assertNull(cumulative.get(1));
        assertEquals(.32, cumulative.get(2), 1e-12);
        var strategy = new StrategyPortfolio.Strategy("s", "X", "trend", portfolio, Map.of("window", 3), List.of());
        Path file = temporaryDirectory.resolve("nested/strategy.json");
        assertEquals(file.toString(), strategy.save(file));
        var restored = StrategyPortfolio.Strategy.load(file);
        assertEquals(strategy.name(), restored.name());
        assertEquals(strategy.portfolio().data(), restored.portfolio().data());
        assertEquals(strategy.params().get("window"), restored.params().get("window"));
    }

    @Test void portfolioRequiresDateAndReturns() {
        assertThrows(IllegalArgumentException.class,
                () -> new StrategyPortfolio.Portfolio("bad", List.of(Map.of("returns", .1)), Map.of()));
    }

    private static Map<String, ?> row(String date, Double price, Double signal) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("date", date); row.put("C", price); row.put("signal", signal);
        return row;
    }

    private static Map<String, Object> point(String date, Double returns) {
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("date", date); point.put("returns", returns);
        return point;
    }
}
