package com.tradeswift.etl;

import java.util.ArrayList;
import java.util.List;

/** Core of etl.get_or_generate_data.convert_data.turn_daily_into_returns. */
public final class DailyReturns {
    private DailyReturns() {}

    public record PricePoint(Object date, Double close) {}
    public record ReturnPoint(Object date, Double value) {}

    /**
     * Compute ordered close-to-close simple returns. Missing close values are
     * forward-filled as pandas pct_change did in the reference implementation;
     * rows whose return is NaN are dropped.
     */
    public static List<ReturnPoint> calculate(List<PricePoint> prices) {
        List<ReturnPoint> returns = new ArrayList<>();
        Double previous = null;
        for (PricePoint point : prices) {
            Double close = point.close();
            if (close != null && close.isNaN()) close = null;
            Double effective = close == null ? previous : close;
            if (previous != null && effective != null) {
                double value = effective / previous - 1.0;
                if (!Double.isNaN(value)) returns.add(new ReturnPoint(point.date(), value));
            }
            if (effective != null) previous = effective;
        }
        return returns;
    }
}
