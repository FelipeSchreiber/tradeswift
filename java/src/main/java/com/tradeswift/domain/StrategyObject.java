package com.tradeswift.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.LocalTime;
import java.time.Instant;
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

    /** Parse the public JSON contract, including Python model defaults and the {@code ret} input alias. */
    public static StrategyObject fromJson(String source) {
        try {
            JsonNode root = JSON.readTree(source);
            if (root == null || !root.isObject()) throw new IllegalArgumentException("strategy must be an object");
            rejectExtras(root, List.of("id", "name", "model", "description", "params", "returns"));
            String id = requiredText(root, "id");
            String name = requiredText(root, "name");
            String model = requiredText(root, "model");
            String description = root.has("description") ? text(root.get("description"), "description") : "";
            Map<String, Double> params = new LinkedHashMap<>();
            JsonNode rawParams = root.get("params");
            if (rawParams != null) {
                if (!rawParams.isObject()) throw new IllegalArgumentException("params must be an object");
                rawParams.fields().forEachRemaining(entry -> params.put(entry.getKey(), numeric(entry.getValue())));
            }
            JsonNode rawReturns = root.get("returns");
            if (rawReturns == null || !rawReturns.isArray()) throw new IllegalArgumentException("returns must be an array");
            List<ReturnPoint> points = new ArrayList<>(rawReturns.size());
            rawReturns.forEach(point -> {
                if (!point.isObject()) throw new IllegalArgumentException("return point must be an object");
                rejectExtras(point, List.of("date", "return", "ret"));
                if (point.has("return") && point.has("ret")) throw new IllegalArgumentException("return alias provided twice");
                JsonNode rawDate = point.get("date");
                if (rawDate == null) throw new IllegalArgumentException("date is required");
                LocalDate date = contractDate(rawDate);
                JsonNode rawValue = point.has("return") ? point.get("return") : point.get("ret");
                if (rawValue == null) throw new IllegalArgumentException("return is required");
                points.add(new ReturnPoint(date, numeric(rawValue)));
            });
            return new StrategyObject(id, name, model, description, params, points);
        } catch (IOException error) {
            throw new IllegalArgumentException("invalid strategy JSON", error);
        }
    }

    private static void rejectExtras(JsonNode object, List<String> allowed) {
        object.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) throw new IllegalArgumentException("extra field: " + field);
        });
    }

    private static String requiredText(JsonNode object, String field) {
        JsonNode value = object.get(field);
        if (value == null) throw new IllegalArgumentException(field + " is required");
        return text(value, field);
    }

    private static String text(JsonNode value, String field) {
        if (!value.isTextual()) throw new IllegalArgumentException(field + " must be a string");
        return value.textValue();
    }

    private static double numeric(JsonNode value) {
        if (value.isNumber()) return value.doubleValue();
        if (value.isBoolean()) return value.booleanValue() ? 1.0 : 0.0;
        if (value.isTextual()) return Double.parseDouble(value.textValue().trim().replaceAll("(?<=\\d)_(?=\\d)", ""));
        throw new IllegalArgumentException("value must be numeric");
    }

    private static LocalDate contractDate(JsonNode value) {
        String text = value.isTextual() ? value.textValue().trim() : value.isNumber() ? value.asText() : null;
        if (text == null) throw new IllegalArgumentException("date must be a valid date or datetime");
        if (text.matches("[+-]?\\d+(?:\\.\\d+)?")) {
            double raw = Double.parseDouble(text);
            double seconds = Math.abs(raw) > 20_000_000_000.0 ? raw / 1000.0 : raw;
            long whole = (long) seconds;
            if (seconds != whole || Math.floorMod(whole, 86_400) != 0)
                throw new IllegalArgumentException("datetime must be an exact UTC date");
            return Instant.ofEpochSecond(whole).atOffset(java.time.ZoneOffset.UTC).toLocalDate();
        }
        if (text.length() == 10) return LocalDate.parse(text);
        String normalized = text.replace(' ', 'T');
        if (normalized.endsWith("Z") || normalized.endsWith("z")) normalized = normalized.substring(0, normalized.length() - 1);
        else {
            java.util.regex.Matcher zone = java.util.regex.Pattern
                    .compile("([+-])(\\d{2})(?::?(\\d{2}))?$").matcher(normalized.substring(10));
            if (zone.find()) {
                int hours = Integer.parseInt(zone.group(2));
                int minutes = zone.group(3) == null ? 0 : Integer.parseInt(zone.group(3));
                if (hours >= 24 || minutes >= 60) throw new IllegalArgumentException("invalid datetime timezone");
                normalized = normalized.substring(0, 10) + normalized.substring(10, 10 + zone.start());
            }
        }
        LocalDateTime local = LocalDateTime.parse(normalized);
        if (!LocalTime.MIDNIGHT.equals(local.toLocalTime()))
            throw new IllegalArgumentException("datetime must be at midnight to convert to a date");
        return local.toLocalDate();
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
