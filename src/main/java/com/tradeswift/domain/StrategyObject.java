package com.tradeswift.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable Java model for the JSON contract in {@code src.strategy_object}. */
public record StrategyObject(String id, String name, String model, String description,
                             Map<String, Double> params, List<ReturnPoint> returns) {
    private static final ObjectMapper JSON = new ObjectMapper();

    public record ReturnPoint(LocalDate date, double value) {
        public ReturnPoint {
            Objects.requireNonNull(date, "date is required");
            if (!Double.isFinite(value)) throw new IllegalArgumentException("retorno deve ser um número finito");
            if (value <= -1.0) throw new IllegalArgumentException("retorno simples deve ser maior que -1 (-100%)");
        }
    }

    public StrategyObject {
        Objects.requireNonNull(id, "id is required");
        Objects.requireNonNull(name, "name is required");
        Objects.requireNonNull(model, "model is required");
        Objects.requireNonNull(description, "description is required");
        params = Map.copyOf(Objects.requireNonNull(params, "params is required"));
        returns = List.copyOf(Objects.requireNonNull(returns, "returns is required"));
        if (returns.size() < 2) throw new IllegalArgumentException("returns must contain at least two points");
        for (int i = 1; i < returns.size(); i++) {
            if (!returns.get(i).date().isAfter(returns.get(i - 1).date()))
                throw new IllegalArgumentException("dates in returns must be strictly increasing and unique");
        }
    }

    /** Python {@code make_strategy}: float-coerce parameters/returns and zip the input vectors. */
    public static StrategyObject makeStrategy(String id, String name, String model, String description,
                                              Map<String, ? extends Number> params,
                                              List<?> dates, List<? extends Number> values) {
        Objects.requireNonNull(params, "params is required");
        Objects.requireNonNull(dates, "dates is required");
        Objects.requireNonNull(values, "returns are required");
        Map<String, Double> numericParams = new LinkedHashMap<>();
        params.forEach((key, value) -> numericParams.put(key, Objects.requireNonNull(value).doubleValue()));
        List<ReturnPoint> points = new ArrayList<>(Math.min(dates.size(), values.size()));
        for (int i = 0; i < Math.min(dates.size(), values.size()); i++)
            points.add(new ReturnPoint(asDate(dates.get(i)), Objects.requireNonNull(values.get(i)).doubleValue()));
        return new StrategyObject(id, name, model, description, numericParams, points);
    }

    /** JSON-mode serialization uses the public alias {@code return}, never the Java field name. */
    public Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("name", name);
        result.put("model", model);
        result.put("description", description);
        result.put("params", params);
        result.put("returns", returns.stream().map(point -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", point.date().toString());
            row.put("return", point.value());
            return row;
        }).toList());
        return result;
    }

    /** Convert validated returns to the generic table consumed by the evaluator. */
    public List<Map<String, Object>> toTable() {
        return returns.stream().map(point -> Map.<String, Object>of(
                "date", point.date().toString(), "return", point.value())).toList();
    }

    /** The same aliased JSON Schema exposed at {@code GET /api/evaluation/schema}. */
    public static JsonNode jsonSchema() {
        try (InputStream input = StrategyObject.class.getResourceAsStream("/strategy-schema.json")) {
            if (input == null) throw new IllegalStateException("strategy-schema.json is missing");
            return JSON.readTree(input);
        } catch (IOException error) {
            throw new IllegalStateException("could not load strategy schema", error);
        }
    }

    private static LocalDate asDate(Object value) {
        Objects.requireNonNull(value, "date is required");
        if (value instanceof LocalDate date) return date;
        if (value instanceof LocalDateTime dateTime) return dateTime.toLocalDate();
        if (value instanceof OffsetDateTime dateTime) return dateTime.toLocalDate();
        if (value instanceof Instant instant) return instant.atOffset(java.time.ZoneOffset.UTC).toLocalDate();
        if (value instanceof java.util.Date date)
            return date.toInstant().atOffset(java.time.ZoneOffset.UTC).toLocalDate();
        return LocalDate.parse(value.toString());
    }
}
