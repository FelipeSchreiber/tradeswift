package com.tradeswift.etl;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Intraday-to-daily OHLC aggregation from etl/get_or_generate_data/convert_data/convert_to_daily.py. */
public final class DailyOhlc {
    private DailyOhlc() {}

    public record Tick(String date, String timestamp, Double open, Double high, Double low, Double close) {}
    public record Bar(String date, Double open, Double high, Double low, Double close) {}

    /** Groups dates in ascending order, stable-sorts each group by timestamp, and skips nulls for extrema. */
    public static List<Bar> aggregate(List<Tick> ticks) {
        if (ticks == null) throw new IllegalArgumentException("ticks are required");
        Map<String, List<Tick>> groups = new TreeMap<>();
        for (Tick tick : ticks) {
            if (tick.date() == null || tick.timestamp() == null)
                throw new IllegalArgumentException("date and timestamp are required");
            groups.computeIfAbsent(tick.date(), ignored -> new ArrayList<>()).add(tick);
        }
        List<Bar> result = new ArrayList<>(groups.size());
        for (var group : groups.entrySet()) {
            List<Tick> rows = group.getValue();
            rows.sort(Comparator.comparing(Tick::timestamp));
            Double high = null, low = null;
            for (Tick row : rows) {
                if (row.high() != null && !row.high().isNaN()) high = high == null ? row.high() : Math.max(high, row.high());
                if (row.low() != null && !row.low().isNaN()) low = low == null ? row.low() : Math.min(low, row.low());
            }
            result.add(new Bar(group.getKey(), rows.get(0).open(), high, low, rows.get(rows.size() - 1).close()));
        }
        return result;
    }
}
