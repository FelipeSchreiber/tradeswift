package com.tradeswift.math;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Core of {@code backtest_engine/backtest_engine.py}, without its Plotly UI. */
public final class BacktestEngine {
    private BacktestEngine() {}

    public record PricePoint(LocalDate date, double close) {}

    public record SignalPoint(LocalDate date, double signal) {}

    public record BacktestPoint(LocalDate date, double close, double position,
                                double marketReturn, double strategyReturn,
                                double cumulativeReturn) {}

    /**
     * Applies the prior row's signal to each close-to-close price return, after
     * left-joining signals onto the ordered price dates. Missing signals and
     * rows without a computable return are omitted as pandas {@code dropna} does.
     * Dates in both inputs must be unique; duplicate-index joins are not modeled.
     */
    public static List<BacktestPoint> run(List<PricePoint> prices, List<SignalPoint> signals) {
        Map<LocalDate, Double> signalByDate = new HashMap<>();
        for (SignalPoint point : signals) signalByDate.put(point.date(), point.signal());

        List<BacktestPoint> result = new ArrayList<>();
        Double previousClose = null;
        Double previousSignal = null;
        double equity = 1.0;
        for (PricePoint price : prices) {
            Double effectiveClose = Double.isFinite(price.close()) ? price.close() : previousClose;
            Double marketReturn = previousClose == null || effectiveClose == null
                    ? null : effectiveClose / previousClose - 1.0;
            Double position = previousSignal;
            Double signal = signalByDate.get(price.date());

            if (marketReturn != null && position != null && Double.isFinite(position)) {
                double strategyReturn = marketReturn * position;
                equity *= 1.0 + strategyReturn;
                result.add(new BacktestPoint(price.date(), price.close(), position,
                        marketReturn, strategyReturn, equity));
            }
            previousClose = effectiveClose;
            previousSignal = signal;
        }
        return List.copyOf(result);
    }
}
