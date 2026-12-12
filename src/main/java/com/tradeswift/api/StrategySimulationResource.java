package com.tradeswift.api;

import com.fasterxml.jackson.databind.node.TextNode;
import com.tradeswift.math.StrategySimulation;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jboss.logging.Logger;

@Path("/api/evaluation/strategies")
@Produces(MediaType.APPLICATION_JSON)
public class StrategySimulationResource {
    private static final Logger LOG = Logger.getLogger(StrategySimulationResource.class);
    @Context UriInfo uri;

    @GET
    public Response strategies() {
        List<Map<String, Object>> errors = new ArrayList<>();
        String pointsText = last("pontos"), muText = last("mu"), sigmaText = last("sigma");
        Integer points = points(pointsText, errors);
        Double mu = number("mu", muText, .12, -2, 2, false, errors);
        Double sigma = number("sigma", sigmaText, .18, 0, 5, true, errors);
        if (!errors.isEmpty()) return Response.status(422).entity(Map.of("detail", errors)).build();
        try {
            return Response.ok(Map.of("strategies", StrategySimulation.generate(points, mu, sigma),
                    "params", Map.of("pontos", points, "mu", mu, "sigma", sigma),
                    "defaults", Map.of("pontos", 3780, "mu", .12, "sigma", .18))).build();
        } catch (IllegalArgumentException ex) {
            LOG.error("Strategy simulation failed", ex);
            return Response.serverError().type(MediaType.TEXT_PLAIN_TYPE).entity("Internal Server Error").build();
        }
    }

    private String last(String name) {
        List<String> values = uri.getQueryParameters().get(name);
        return values == null || values.isEmpty() ? null : values.getLast();
    }

    private static Integer points(String text, List<Map<String, Object>> errors) {
        if (text == null) return 3780;
        BigInteger value;
        try {
            String numeric = text.trim();
            if (!numeric.matches("[+-]?\\d(?:_?\\d)*(?:\\.0(?:_?0)*)?"))
                throw new NumberFormatException("invalid integer");
            value = new BigDecimal(numeric.replace("_", "")).toBigIntegerExact();
        } catch (NumberFormatException | ArithmeticException ex) {
            EvaluationResource.error(errors, "int_parsing", List.of("query", "pontos"),
                    "Input should be a valid integer, unable to parse string as an integer", text, null);
            return null;
        }
        if (value.compareTo(BigInteger.valueOf(5040)) > 0) {
            bound(errors, "pontos", text, "less_than_equal", "less than or equal to", "le", 5040);
            return null;
        }
        if (value.compareTo(BigInteger.valueOf(60)) < 0) {
            bound(errors, "pontos", text, "greater_than_equal", "greater than or equal to", "ge", 60);
            return null;
        }
        return value.intValueExact();
    }

    private static Double number(String name, String text, double fallback, double min, double max,
            boolean exclusiveMin, List<Map<String, Object>> errors) {
        if (text == null) return fallback;
        Double value = EvaluationResource.number(TextNode.valueOf(text), List.of("query", name), errors, false);
        if (value == null) return null;
        if (!(value <= max)) {
            bound(errors, name, text, "less_than_equal", "less than or equal to", "le", max);
            return null;
        }
        if (exclusiveMin ? !(value > min) : !(value >= min)) {
            bound(errors, name, text, exclusiveMin ? "greater_than" : "greater_than_equal",
                    exclusiveMin ? "greater than" : "greater than or equal to", exclusiveMin ? "gt" : "ge", min);
            return null;
        }
        return value;
    }

    private static void bound(List<Map<String, Object>> errors, String name, String input, String type,
            String comparison, String operator, Number limit) {
        String rendered = limit.doubleValue() == limit.longValue() ? Long.toString(limit.longValue()) : limit.toString();
        EvaluationResource.error(errors, type, List.of("query", name),
                "Input should be " + comparison + " " + rendered, input, Map.of(operator, limit));
    }
}
