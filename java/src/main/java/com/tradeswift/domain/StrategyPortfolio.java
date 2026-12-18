package com.tradeswift.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;

/** Native Java representation of Python's Strategy and Portfolio containers. */
public final class StrategyPortfolio {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private StrategyPortfolio() {}

    /** Convert discrete signals into a persistent position and daily simple returns. */
    public static List<Map<String, Object>> computeReturnsFromSignal(
            List<Map<String, ?>> rows, String priceColumn, String signalColumn) {
        Set<String> required = Set.of("date", priceColumn, signalColumn);
        for (Map<String, ?> row : rows) {
            if (!row.keySet().containsAll(required)) {
                Set<String> missing = new HashSet<>(required);
                missing.removeAll(row.keySet());
                throw new IllegalArgumentException("Missing columns: " + missing.stream().sorted().toList());
            }
        }
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        Double position = 0.0;
        Double previousPrice = null;
        for (Map<String, ?> row : rows) {
            Double signal = numberOrNull(row.get(signalColumn), signalColumn);
            if (signal != null && !signal.isNaN() && signal != 0.0) position = signal;
            Double price = numberOrNull(row.get(priceColumn), priceColumn);
            Double effectivePrice = price == null || price.isNaN() ? previousPrice : price;
            double dailyReturn = previousPrice == null || effectivePrice == null
                    ? 0.0 : effectivePrice / previousPrice - 1.0;
            if (Double.isNaN(dailyReturn)) dailyReturn = 0.0;
            LinkedHashMap<String, Object> output = new LinkedHashMap<>();
            output.put("date", row.get("date"));
            output.put("returns", position * dailyReturn);
            result.add(output);
            if (effectivePrice != null && !effectivePrice.isNaN()) previousPrice = effectivePrice;
        }
        return result;
    }

    private static Double numberOrNull(Object value, String column) {
        if (value == null) return null;
        if (value instanceof Number number) return number.doubleValue();
        throw new IllegalArgumentException("Column '" + column + "' must contain numeric values");
    }

    public record Portfolio(String name, List<Map<String, Object>> data, Map<String, Object> metadata) {
        public Portfolio {
            data = List.copyOf(data);
            metadata = immutableMap(metadata);
            for (Map<String, Object> row : data) {
                if (!row.containsKey("date") || !row.containsKey("returns")) {
                    throw new IllegalArgumentException("Portfolio.data must contain date and returns columns");
                }
            }
        }

        /** pandas Series.cumprod semantics: a null remains null and later values continue. */
        public List<Double> cumulativeReturns() {
            List<Double> result = new ArrayList<>(data.size());
            double product = 1.0;
            for (Map<String, Object> row : data) {
                Object value = row.get("returns");
                if (value == null) {
                    result.add(null);
                } else if (value instanceof Number number) {
                    product *= 1.0 + number.doubleValue();
                    result.add(product - 1.0);
                } else {
                    throw new IllegalArgumentException("Portfolio returns must be numeric");
                }
            }
            return result;
        }
    }

    public record Strategy(String name, String asset, String indicator, Portfolio portfolio,
                           Map<String, Object> params, List<Map<String, Object>> signals) {
        public Strategy {
            params = immutableMap(params);
            signals = signals == null ? List.of() : List.copyOf(signals);
        }

        /** Save in a portable JSON form understood by the Java and C++ ports. */
        public String save(Path path) throws IOException {
            Path absolute = path.toAbsolutePath().normalize();
            Path parent = absolute.getParent();
            if (parent != null) Files.createDirectories(parent);
            MAPPER.writeValue(absolute.toFile(), this);
            return path.toString();
        }

        public static Strategy load(Path path) throws IOException {
            return MAPPER.readValue(path.toFile(), Strategy.class);
        }
    }

    private static Map<String, Object> immutableMap(Map<String, Object> value) {
        return value == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }
}
