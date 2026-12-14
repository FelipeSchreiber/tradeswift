package com.tradeswift.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.tradeswift.math.MarketSurface;
import com.tradeswift.math.ObservedVolatility;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jboss.logging.Logger;

@Path("/api")
@Consumes(MediaType.WILDCARD)
@Produces(MediaType.APPLICATION_JSON)
public class SurfaceResource {
    private static final Logger LOG = Logger.getLogger(SurfaceResource.class);
    @Inject ObjectMapper mapper;
    @Context HttpHeaders headers;

    @POST
    @Path("/surface")
    public Response surface(String raw, @QueryParam("profile") String profile) {
        return generate(raw, false, "backend".equals(profile));
    }

    @POST
    @Path("/observed-vol")
    public Response observedVol(String raw) {
        return generate(raw, true, false);
    }

    private Response generate(String raw, boolean observed, boolean extended) {
        List<Map<String, Object>> errors = new ArrayList<>();
        JsonNode body = null;
        if (raw != null && !raw.isEmpty()) {
            try {
                MediaType media = headers.getMediaType();
                boolean json = media == null || media.getSubtype().equalsIgnoreCase("json")
                        || media.getSubtype().toLowerCase().endsWith("+json");
                body = json ? mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(raw)
                        : TextNode.valueOf(raw);
            } catch (JsonProcessingException e) {
                int pos = (int) Math.min(raw.length(), Math.max(0, e.getLocation().getCharOffset() - 1));
                String reason = raw.strip().equals("{")
                        ? "Expecting property name enclosed in double quotes" : "Expecting value";
                if (raw.strip().equals("{")) pos = raw.length();
                EvaluationResource.error(errors, "json_invalid", List.of("body", pos), "JSON decode error",
                        Map.of(), Map.of("error", reason));
                return Response.status(422).entity(Map.of("detail", errors)).build();
            }
        }
        if (body == null) {
            EvaluationResource.error(errors, "missing", List.of("body"), "Field required", null, null);
        } else if (!body.isObject()) {
            EvaluationResource.error(errors, "model_attributes_type", List.of("body"),
                    "Input should be a valid dictionary or object to extract fields from", body, null);
        } else {
            Double spot = field(body, "spot", 5.4, errors);
            Double rd = field(body, "rd", .105, errors);
            Double rf = field(body, "rf", .05, errors);
            BigInteger seed = integerField(body, errors);
            Double noise = field(body, "noise_bps", 15, errors);
            if (errors.isEmpty()) {
                try {
                    var parameters = new MarketSurface.Parameters(spot, rd, rf, seed, noise);
                    return Response.ok(observed ? ObservedVolatility.generate(parameters) : response(parameters, extended)).build();
                } catch (IllegalArgumentException | ArithmeticException e) {
                    LOG.error("Market surface generation failed", e);
                    return Response.serverError().type(MediaType.TEXT_PLAIN_TYPE).entity("Internal Server Error").build();
                }
            }
        }
        return Response.status(422).entity(Map.of("detail", errors)).build();
    }

    private static Double field(JsonNode body, String name, double defaultValue, List<Map<String, Object>> errors) {
        JsonNode value = body.get(name);
        if (value == null) return defaultValue;
        return EvaluationResource.number(value, List.of("body", name), errors, false);
    }

    private static BigInteger integerField(JsonNode body, List<Map<String, Object>> errors) {
        JsonNode value = body.get("seed");
        if (value == null) return BigInteger.valueOf(42);
        try {
            if (value.isBoolean()) return value.asBoolean() ? BigInteger.ONE : BigInteger.ZERO;
            if (value.isNumber() || value.isTextual()) return new BigDecimal(value.asText().trim()).toBigIntegerExact();
        } catch (NumberFormatException e) {
            EvaluationResource.error(errors, "int_parsing", List.of("body", "seed"),
                    "Input should be a valid integer, unable to parse string as an integer", value, null);
            return null;
        } catch (ArithmeticException e) {
            EvaluationResource.error(errors, "int_from_float", List.of("body", "seed"),
                    "Input should be a valid integer, got a number with a fractional part", value, null);
            return null;
        }
        EvaluationResource.error(errors, "int_type", List.of("body", "seed"),
                "Input should be a valid integer", value, null);
        return null;
    }

    private static double rounded(double value, double factor) {
        double result = Math.rint(value * factor) / factor;
        if (!Double.isFinite(result)) throw new ArithmeticException("rounded surface value is non-finite");
        return result;
    }

    private static Map<String, Object> response(MarketSurface.Parameters p, boolean extended) {
        var points = extended ? MarketSurface.generate(p) : MarketSurface.generateOptionsSurface(p);
        List<Double> ks = new ArrayList<>(), ts = new ArrayList<>();
        List<List<Double>> z = new ArrayList<>();
        List<Map<String, Object>> rows = new ArrayList<>(), atm = new ArrayList<>();
        List<String> tenors = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            var point = points.get(i);
            if (i < 9) ks.add(rounded(point.logMoneyness(), 10000));
            if (i % 9 == 0) {
                ts.add(point.time());
                tenors.add(point.tenor());
                z.add(new ArrayList<>());
            }
            z.get(i / 9).add(point.impliedVolatility());
            rows.add(Map.of("tenor", point.tenor(), "T", point.time(),
                    "F", rounded(point.forward(), 10000), "k", rounded(point.logMoneyness(), 10000),
                    "K", rounded(point.strike(), 10000), "iv", rounded(point.impliedVolatility(), 1000000)));
            if (i % 9 == 4)
                atm.add(Map.of("tenor", point.tenor(), "T", point.time(), "iv", point.impliedVolatility()));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("params", Map.of("spot", p.spot(), "rd", p.domesticRate(), "rf", p.foreignRate(),
                "seed", p.seed(), "noise_bps", p.noiseBps()));
        result.put("ks", ks);
        result.put("Ts", ts);
        result.put("z", z);
        result.put("points", rows);
        result.put("atm", atm);
        result.put("tenors", tenors);
        return result;
    }
}
