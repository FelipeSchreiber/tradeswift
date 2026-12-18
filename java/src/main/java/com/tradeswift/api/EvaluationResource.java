package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.node.TextNode;
import com.tradeswift.domain.StrategyObject;
import com.tradeswift.math.StrategyEvaluation;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jboss.logging.Logger;

@Path("/api/evaluation/evaluate")
@Consumes(MediaType.WILDCARD)
@Produces(MediaType.APPLICATION_JSON)
public class EvaluationResource {
    private static final Logger LOG = Logger.getLogger(EvaluationResource.class);
    private static final Set<String> FIELDS = Set.of("id", "name", "model", "description", "params", "returns");
    private static final Set<String> POINT_FIELDS = Set.of("date", "return", "ret");
    @Inject ObjectMapper mapper;
    @Context HttpHeaders headers;

    @POST
    public Response evaluate(String raw) {
        List<Map<String, Object>> errors = new ArrayList<>();
        JsonNode body = null;
        if (raw != null && !raw.isEmpty()) {
            try {
                MediaType media = headers.getMediaType();
                if (media != null && (media.getSubtype().equalsIgnoreCase("json") || media.getSubtype().toLowerCase().endsWith("+json")))
                    body = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                            .with(JsonParser.Feature.ALLOW_NON_NUMERIC_NUMBERS).readTree(raw);
                else body = TextNode.valueOf(raw);
            } catch (JsonProcessingException e) {
                long offset = Math.max(0, e.getLocation().getCharOffset() - 1);
                int pos = (int) Math.min(raw.length(), offset);
                if (pos < raw.length() && raw.charAt(pos) == ',') pos++;
                while (pos < raw.length() && Character.isWhitespace(raw.charAt(pos))) pos++;
                if (e.getOriginalMessage().startsWith("Unrecognized token")) {
                    while (pos > 0 && Character.isLetterOrDigit(raw.charAt(pos - 1))) pos--;
                }
                if (raw.strip().equals("{")) pos = 1;
                String prefix = raw.substring(0, pos).stripTrailing();
                String reason = prefix.endsWith("{") || prefix.endsWith(",") && raw.stripLeading().startsWith("{")
                        ? "Expecting property name enclosed in double quotes" : "Expecting value";
                if (e.getOriginalMessage().startsWith("Trailing token")) reason = "Extra data";
                if (e.getOriginalMessage().contains("expecting a colon")) reason = "Expecting ':' delimiter";
                if (e.getOriginalMessage().contains("expecting comma to separate")) reason = "Expecting ',' delimiter";
                if (e.getOriginalMessage().contains("end-of-input in a String")
                        || e.getOriginalMessage().contains("end-of-input in VALUE_STRING")
                        || e.getOriginalMessage().contains("closing quote")) {
                    reason = "Unterminated string starting at";
                    pos = raw.lastIndexOf('"');
                } else if (e.getOriginalMessage().contains("end-of-input: expected close marker")) {
                    pos = raw.length();
                    String trimmed = raw.stripTrailing();
                    if (trimmed.endsWith(",")) reason = trimmed.startsWith("{")
                            ? "Expecting property name enclosed in double quotes" : "Expecting value";
                    else if (!trimmed.endsWith("{") && !trimmed.endsWith("[")) reason = "Expecting ',' delimiter";
                }
                error(errors, "json_invalid", List.of("body", pos), "JSON decode error", Map.of(), Map.of("error", reason));
                return Response.status(422).entity(Map.of("detail", errors)).build();
            }
        }
        if ((body == null || body.isMissingNode()) && raw != null && !raw.isEmpty() && headers.getMediaType() != null
                && headers.getMediaType().getSubtype().equalsIgnoreCase("json")) {
            error(errors, "json_invalid", List.of("body", raw.length()), "JSON decode error", Map.of(), Map.of("error", "Expecting value"));
        } else if (body == null) {
            error(errors, "missing", List.of("body"), "Field required", null, null);
        } else if (body.isNull()) {
            error(errors, "model_attributes_type", List.of("body"), "Input should be a valid dictionary or object to extract fields from", body, null);
        } else if (!body.isObject()) {
            error(errors, "model_attributes_type", List.of("body"), "Input should be a valid dictionary or object to extract fields from", body, null);
        } else {
            for (String field : List.of("id", "name", "model", "description")) {
                JsonNode value = body.get(field);
                if (value == null && !field.equals("description"))
                    error(errors, "missing", List.of("body", field), "Field required", body, null);
                else if (value != null && !value.isTextual())
                    error(errors, "string_type", List.of("body", field), "Input should be a valid string", value, null);
            }
            JsonNode params = body.get("params");
            if (params != null) {
                if (!params.isObject())
                    error(errors, "dict_type", List.of("body", "params"), "Input should be a valid dictionary", params, null);
                else params.fields().forEachRemaining(e -> number(e.getValue(), List.of("body", "params", e.getKey()), errors, false));
            }
            JsonNode returns = body.get("returns");
            List<LocalDate> dates = new ArrayList<>();
            List<Double> values = new ArrayList<>();
            if (returns == null) error(errors, "missing", List.of("body", "returns"), "Field required", body, null);
            else if (!returns.isArray()) error(errors, "list_type", List.of("body", "returns"), "Input should be a valid list", returns, null);
            else {
                int before = errors.size();
                for (int i = 0; i < returns.size(); i++) {
                    JsonNode point = returns.get(i);
                    List<Object> base = List.of("body", "returns", i);
                    if (!point.isObject()) {
                        error(errors, "model_attributes_type", base, "Input should be a valid dictionary or object to extract fields from", point, null);
                        continue;
                    }
                    JsonNode dateNode = point.get("date");
                    LocalDate date = null;
                    if (dateNode == null) error(errors, "missing", loc(base, "date"), "Field required", point, null);
                    else date = date(dateNode, loc(base, "date"), errors);
                    JsonNode value = point.has("return") ? point.get("return") : point.get("ret");
                    Double number = null;
                    if (value == null) error(errors, "missing", loc(base, "return"), "Field required", point, null);
                    else number = number(value, loc(base, point.has("return") ? "return" : "ret"), errors, true);
                    extras(point, POINT_FIELDS, base, errors, point.has("return") && point.has("ret") ? "ret" : null);
                    dates.add(date);
                    values.add(number);
                }
                if (errors.size() == before && returns.size() < 2)
                    error(errors, "too_short", List.of("body", "returns"), "List should have at least 2 items after validation, not " + returns.size(), returns,
                            Map.of("field_type", "List", "min_length", 2, "actual_length", returns.size()));
            }
            extras(body, FIELDS, List.of("body"), errors, null);
            if (errors.isEmpty()) {
                for (int i = 1; i < dates.size(); i++) {
                    if (!dates.get(i).isAfter(dates.get(i - 1))) {
                        String msg = "datas de 'returns' devem ser estritamente crescentes e sem duplicatas (" + dates.get(i - 1) + " seguido de " + dates.get(i) + ")";
                        error(errors, "value_error", List.of("body"), "Value error, " + msg, body, Map.of("error", Map.of()));
                        break;
                    }
                }
                if (errors.isEmpty()) {
                    try {
                        Map<String, Double> numericParams = new LinkedHashMap<>();
                        if (params != null && params.isObject()) params.fields().forEachRemaining(entry ->
                                numericParams.put(entry.getKey(), number(entry.getValue(),
                                        List.of("body", "params", entry.getKey()), errors, false)));
                        String description = body.hasNonNull("description") ? body.get("description").asText() : "";
                        StrategyObject strategy = StrategyObject.makeStrategy(body.get("id").asText(),
                                body.get("name").asText(), body.get("model").asText(), description,
                                numericParams, dates, values);
                        List<LocalDate> validatedDates = strategy.returns().stream()
                                .map(StrategyObject.ReturnPoint::date).toList();
                        List<Double> validatedReturns = strategy.returns().stream()
                                .map(StrategyObject.ReturnPoint::value).toList();
                        return Response.ok(StrategyEvaluation.evaluate(validatedDates, validatedReturns,
                                strategy.id(), strategy.name(), strategy.model())).build();
                    } catch (RuntimeException e) {
                        LOG.error("Strategy evaluation failed", e);
                        return Response.serverError().type(MediaType.TEXT_PLAIN_TYPE).entity("Internal Server Error").build();
                    }
                }
            }
        }
        for (Map<String, Object> issue : errors) {
            if (hasNonFinite(issue.get("input"))) {
                LOG.error("Strategy evaluation validation produced non-finite output");
                return Response.serverError().type(MediaType.TEXT_PLAIN_TYPE).entity("Internal Server Error").build();
            }
        }
        return Response.status(422).entity(Map.of("detail", errors)).build();
    }

    private static List<Object> loc(List<Object> base, Object field) {
        List<Object> result = new ArrayList<>(base);
        result.add(field);
        return result;
    }

    private static void extras(JsonNode obj, Set<String> allowed, List<Object> base, List<Map<String, Object>> errors, String extra) {
        Iterator<Map.Entry<String, JsonNode>> fields = obj.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            if (!allowed.contains(field.getKey()) || field.getKey().equals(extra))
                error(errors, "extra_forbidden", loc(base, field.getKey()), "Extra inputs are not permitted", field.getValue(), null);
        }
    }

    static Double number(JsonNode node, List<Object> location, List<Map<String, Object>> errors, boolean validateReturn) {
        double result;
        try {
            if (node.isBoolean()) result = node.asBoolean() ? 1 : 0;
            else if (node.isNumber()) result = node.doubleValue();
            else if (node.isTextual()) {
                String text = node.textValue().trim().toLowerCase();
                if (text.matches("[+-]?(inf|infinity)")) result = text.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
                else if (text.matches("[+-]?nan")) result = Double.NaN;
                else result = Double.parseDouble(text.replaceAll("(?<=\\d)_(?=\\d)", ""));
            }
            else throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            boolean text = node.isTextual();
            error(errors, text ? "float_parsing" : "float_type", location,
                    text ? "Input should be a valid number, unable to parse string as a number" : "Input should be a valid number", node, null);
            return null;
        }
        if (validateReturn && (!Double.isFinite(result) || result <= -1)) {
            String msg = !Double.isFinite(result) ? "retorno deve ser um número finito" : "retorno simples deve ser maior que -1 (-100%)";
            error(errors, "value_error", location, "Value error, " + msg, node, Map.of("error", Map.of()));
            return null;
        }
        return result;
    }

    private static LocalDate date(JsonNode node, List<Object> location, List<Map<String, Object>> errors) {
        if (!node.isTextual() && !node.isNumber()) {
            error(errors, "date_type", location, "Input should be a valid date", node, null);
            return null;
        }
        String text = node.asText();
        if (node.isNumber() || text.matches("[+-]?\\d+(?:\\.\\d+)?")) {
            try {
                double raw = Double.parseDouble(text);
                double seconds = Math.abs(raw) > 20_000_000_000.0 ? raw / 1000 : raw;
                long whole = (long) seconds;
                if (seconds != whole || Math.floorMod(whole, 86400) != 0) {
                    error(errors, "date_from_datetime_inexact", location, "Datetimes provided to dates should have zero time - e.g. be exact dates", node, null);
                    return null;
                }
                return Instant.ofEpochSecond(whole).atZone(ZoneOffset.UTC).toLocalDate();
            } catch (RuntimeException e) {
                return dateError(node, location, errors, "dates after 9999 are not supported as unix timestamps");
            }
        }
        if (text.length() < 10) return dateError(node, location, errors, "input is too short");
        if (!text.substring(0, 4).matches("\\d{4}")) return dateError(node, location, errors, "invalid character in year");
        if (text.startsWith("0000")) {
            error(errors, "date_parsing", location, "Input should be a valid date in the format YYYY-MM-DD, year 0 is out of range",
                    node, Map.of("error", "year 0 is out of range"));
            return null;
        }
        if (text.charAt(4) != '-' || text.charAt(7) != '-') return dateError(node, location, errors, "invalid date separator, expected `-`");
        if (!text.substring(5, 7).matches("\\d{2}")) return dateError(node, location, errors, "invalid character in month");
        if (!text.substring(8, 10).matches("\\d{2}")) return dateError(node, location, errors, "invalid character in day");
        int month = Integer.parseInt(text.substring(5, 7));
        if (month < 1 || month > 12) return dateError(node, location, errors, "month value is outside expected range of 1-12");
        try {
            LocalDate result = LocalDate.parse(text.substring(0, 10));
            if (text.length() == 10) return result;
            if ("Tt_ ".indexOf(text.charAt(10)) < 0)
                return dateError(node, location, errors, "invalid datetime separator, expected `T`, `t`, `_` or space");
            String rest = text.substring(11);
            if (rest.matches("\\d\\d:\\d\\d(?::\\d\\d(?:\\.\\d+)?)?(?:[Zz]|[+-]\\d\\d(?::?\\d\\d)?)?")) {
                if (Integer.parseInt(rest.substring(0, 2)) > 23) return dateError(node, location, errors, "hour value is outside expected range of 0-23");
                if (Integer.parseInt(rest.substring(3, 5)) > 59) return dateError(node, location, errors, "minute value is outside expected range of 0-59");
                if (rest.length() >= 8 && rest.charAt(5) == ':' && Integer.parseInt(rest.substring(6, 8)) > 59)
                    return dateError(node, location, errors, "second value is outside expected range of 0-59");
                int tz = Math.max(rest.indexOf('+'), rest.indexOf('-'));
                if (tz >= 0 && Integer.parseInt(rest.substring(tz + 1, tz + 3)) >= 24)
                    return dateError(node, location, errors, "timezone offset must be less than 24 hours");
            }
            if (rest.matches("00:00(?::00(?:\\.0+)?)?(?:[Zz]|[+-]\\d\\d(?::?\\d\\d)?)?")) return result;
            if (rest.matches("\\d\\d:\\d\\d(?::\\d\\d(?:\\.\\d+)?)?(?:[Zz]|[+-]\\d\\d(?::?\\d\\d)?)?")) {
                error(errors, "date_from_datetime_inexact", location, "Datetimes provided to dates should have zero time - e.g. be exact dates", node, null);
                return null;
            }
            return dateError(node, location, errors, "input is too short");
        } catch (DateTimeParseException e) {
            return dateError(node, location, errors, "day value is outside expected range");
        }
    }

    private static LocalDate dateError(JsonNode input, List<Object> location, List<Map<String, Object>> errors, String reason) {
        error(errors, "date_from_datetime_parsing", location, "Input should be a valid date or datetime, " + reason, input, Map.of("error", reason));
        return null;
    }

    static void error(List<Map<String, Object>> errors, String type, List<Object> loc, String message, Object input, Object ctx) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", type);
        e.put("loc", loc);
        e.put("msg", message);
        e.put("input", input);
        if (ctx != null) e.put("ctx", ctx);
        errors.add(e);
    }

    private static boolean hasNonFinite(Object value) {
        if (!(value instanceof JsonNode node)) return false;
        if (node.isFloatingPointNumber() && !Double.isFinite(node.doubleValue())) return true;
        if (node.isContainerNode()) for (JsonNode child : node) if (hasNonFinite(child)) return true;
        return false;
    }
}
