package com.tradeswift.etl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Column-wise first differences from etl.transform_data.take_first_diff_of_x. */
public final class FirstDifference {
    private FirstDifference() {}

    public record Row(Object date, Map<String, Double> values) {}

    /** Keeps dates and column order; the first row and differences across missing values are null. */
    public static List<Row> calculate(List<Row> rows, List<String> columns) {
        if (rows == null || columns == null) throw new IllegalArgumentException("rows and columns are required");
        List<Row> result = new ArrayList<>(rows.size());
        Map<String, Double> previous = null;
        for (Row row : rows) {
            Map<String, Double> differences = new LinkedHashMap<>();
            for (String column : columns) {
                Double current = row.values().get(column);
                Double prior = previous == null ? null : previous.get(column);
                differences.put(column, current == null || prior == null || current.isNaN() || prior.isNaN()
                        ? null : current - prior);
            }
            result.add(new Row(row.date(), differences));
            previous = row.values();
        }
        return result;
    }
}
