package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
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
}
