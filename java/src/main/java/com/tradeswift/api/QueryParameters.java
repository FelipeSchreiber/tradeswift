package com.tradeswift.api;

import jakarta.ws.rs.core.UriInfo;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

final class QueryParameters {
    private QueryParameters() {}

    static String last(UriInfo uri, String name) {
        List<String> values = uri.getQueryParameters().get(name);
        return values == null || values.isEmpty() ? null : values.getLast();
    }

    static BigInteger integer(String name, String text, long fallback, List<Map<String, Object>> errors) {
        if (text == null) return BigInteger.valueOf(fallback);
        try {
            String numeric = text.trim();
            if (!numeric.matches("[+-]?\\d(?:_?\\d)*(?:\\.0(?:_?0)*)?"))
                throw new NumberFormatException("invalid integer");
            return new BigDecimal(numeric.replace("_", "")).toBigIntegerExact();
        } catch (NumberFormatException | ArithmeticException ex) {
            EvaluationResource.error(errors, "int_parsing", List.of("query", name),
                    "Input should be a valid integer, unable to parse string as an integer", text, null);
            return null;
        }
    }
}
