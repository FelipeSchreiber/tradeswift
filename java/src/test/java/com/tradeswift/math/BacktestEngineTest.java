package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class BacktestEngineTest {
    @Test
    void shiftsSignalBeforeApplyingDailyCloseReturns() {
        List<BacktestEngine.BacktestPoint> result = BacktestEngine.run(
                List.of(
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-01"), 100),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-02"), 110),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-03"), 99)),
                List.of(
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-01"), 1),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-02"), -1),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-03"), 0)));

        assertEquals(2, result.size());
        assertEquals(LocalDate.parse("2025-01-02"), result.get(0).date());
        assertEquals(1.0, result.get(0).position());
        assertEquals(0.1, result.get(0).marketReturn(), 1e-15);
        assertEquals(0.1, result.get(0).strategyReturn(), 1e-15);
        assertEquals(1.1, result.get(0).cumulativeReturn(), 1e-15);
        assertEquals(-1.0, result.get(1).position());
        assertEquals(-0.1, result.get(1).marketReturn(), 1e-15);
        assertEquals(0.1, result.get(1).strategyReturn(), 1e-15);
        assertEquals(1.21, result.get(1).cumulativeReturn(), 1e-15);
    }

    @Test
    void forwardFillsMissingCloseForPctChangeAndDropsRowsWithoutLaggedSignals() {
        List<BacktestEngine.BacktestPoint> result = BacktestEngine.run(
                List.of(
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-01"), 100),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-02"), 110),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-03"), Double.NaN),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-04"), 121)),
                List.of(
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-01"), 1),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-02"), 0),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-03"), 1)));

        assertEquals(3, result.size());
        assertEquals(0.0, result.get(1).marketReturn(), 0.0);
        assertEquals(1.21, result.get(2).cumulativeReturn(), 1e-15);
        assertTrue(Double.isNaN(result.get(1).close()));
    }

    @Test
    void plotResultsMatchesPythonPlotlyTracesAndPositionShading() throws Exception {
        var rows = BacktestEngine.run(
                List.of(new BacktestEngine.PricePoint(LocalDate.parse("2025-01-01"), 100),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-02"), 105),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-03"), 110),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-04"), 105),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-05"), 100),
                        new BacktestEngine.PricePoint(LocalDate.parse("2025-01-06"), 105)),
                List.of(new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-01"), 1),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-02"), 1),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-03"), 0),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-04"), -1),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-05"), -1),
                        new BacktestEngine.SignalPoint(LocalDate.parse("2025-01-06"), -1)));
        var figure = BacktestChart.plotResults(rows, "fixture", true);
        var expected = new ObjectMapper().readTree(Files.readString(Path.of("tests/fixtures/backtest-chart-reference.json")));
        assertEquals(expected, new ObjectMapper().valueToTree(figure));
        var traces = (List<java.util.Map<String, Object>>) figure.get("data");
        assertEquals("C", traces.get(0).get("name"));
        assertEquals(List.of(105.0, 110.0, 105.0, 100.0, 105.0), traces.get(0).get("y"));
        assertEquals(List.of(1.05, 1.1, 1.1, 1.1523809523809525, 1.0947619047619048), traces.get(1).get("y"));
        assertEquals(List.of("2025-01-02T00:00:00.000000000", "2025-01-03T00:00:00.000000000",
                "2025-01-04T00:00:00.000000000", "2025-01-05T00:00:00.000000000",
                "2025-01-06T00:00:00.000000000"), traces.get(0).get("x"));
        var layout = (java.util.Map<String, Object>) figure.get("layout");
        var shapes = (List<java.util.Map<String, Object>>) layout.get("shapes");
        assertEquals("2025-01-02 00:00:00", shapes.get(0).get("x0"));
        assertEquals("2025-01-03 00:00:00", shapes.get(0).get("x1"));
        assertEquals("green", shapes.get(0).get("fillcolor"));
        assertEquals(.8, shapes.get(0).get("opacity"));
        assertEquals("red", shapes.get(1).get("fillcolor"));
        assertEquals(.5, shapes.get(1).get("opacity"));
        assertEquals(600, layout.get("height"));
    }
}
