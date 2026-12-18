package com.tradeswift.math;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plotly-compatible representation of the legacy backtest figure and position shading. */
public final class BacktestChart {
    private BacktestChart() {}

    public static Map<String, Object> plotResults(List<BacktestEngine.BacktestPoint> rows) {
        return plotResults(rows, "backtest Results", false);
    }

    public static Map<String, Object> plotResults(List<BacktestEngine.BacktestPoint> rows,
                                                   String graphTitle, boolean shadedArea) {
        List<String> dates = rows.stream().map(row -> row.date() + "T00:00:00.000000000").toList();
        List<Double> closes = rows.stream().map(BacktestEngine.BacktestPoint::close).toList();
        List<Double> equity = rows.stream().map(BacktestEngine.BacktestPoint::cumulativeReturn).toList();
        List<Map<String, Object>> traces = List.of(
                trace("C", dates, closes, "x", "y"),
                trace("strategy equity curve", dates, equity, "x2", "y2"));

        Map<String, Object> layout = new LinkedHashMap<>();
        layout.put("title", Map.of("text", graphTitle));
        layout.put("height", 600);
        layout.put("xaxis", Map.of("anchor", "y", "domain", List.of(0.0, 1.0), "matches", "x2",
                "showticklabels", false, "title", Map.of("text", "date")));
        layout.put("yaxis", Map.of("anchor", "x", "domain", List.of(0.55, 1.0),
                "title", Map.of("text", "C"), "showgrid", false));
        layout.put("xaxis2", Map.of("anchor", "y2", "domain", List.of(0.0, 1.0),
                "title", Map.of("text", "date"), "showgrid", false));
        layout.put("yaxis2", Map.of("anchor", "x2", "domain", List.of(0.0, 0.45),
                "title", Map.of("text", "cumulative Return"), "showgrid", false));
        layout.put("annotations", List.of(
                annotation("C", 1.0), annotation("strategy equity curve", 0.45)));
        layout.put("shapes", shadedArea ? shades(rows) : List.of());

        Map<String, Object> figure = new LinkedHashMap<>();
        figure.put("data", traces);
        figure.put("layout", layout);
        return figure;
    }

    private static Map<String, Object> trace(String name, List<String> dates, List<Double> values,
                                              String xAxis, String yAxis) {
        return Map.of("type", "scatter", "mode", "lines", "name", name,
                "x", dates, "y", values, "xaxis", xAxis, "yaxis", yAxis);
    }

    private static Map<String, Object> annotation(String text, double y) {
        return Map.of("font", Map.of("size", 16), "showarrow", false, "text", text,
                "x", 0.5, "xanchor", "center", "xref", "paper", "y", y,
                "yanchor", "bottom", "yref", "paper");
    }

    private static List<Map<String, Object>> shades(List<BacktestEngine.BacktestPoint> rows) {
        List<Map<String, Object>> shapes = new ArrayList<>();
        LocalDate start = null;
        for (int i = 0; i < rows.size(); i++) {
            Double signal = rows.get(i).signal();
            if (signal != null && (signal == 1.0 || signal == -1.0)) {
                if (start == null) start = rows.get(i).date();
                boolean last = i == rows.size() - 1;
                Double next = last ? null : rows.get(i + 1).signal();
                if (last || next == null || next == 0.0 || next.doubleValue() != signal.doubleValue()) {
                    LocalDate end = last ? rows.get(i).date() : rows.get(i + 1).date();
                    shapes.add(shape(start, end, signal == 1.0 ? "green" : "red", last ? 0.5 : 0.8));
                    start = null;
                }
            } else if (start != null) {
                Double previous = rows.get(i - 1).signal();
                shapes.add(shape(start, rows.get(i).date(), previous != null && previous == 1.0 ? "green" : "red", 0.8));
                start = null;
            }
        }
        return shapes;
    }

    private static Map<String, Object> shape(LocalDate start, LocalDate end, String color, double opacity) {
        return Map.ofEntries(Map.entry("type", "rect"), Map.entry("xref", "x"),
                Map.entry("yref", "y domain"), Map.entry("x0", start + " 00:00:00"),
                Map.entry("x1", end + " 00:00:00"), Map.entry("y0", 0), Map.entry("y1", 1),
                Map.entry("fillcolor", color), Map.entry("opacity", opacity),
                Map.entry("layer", "below"), Map.entry("line", Map.of("width", 0)));
    }
}
