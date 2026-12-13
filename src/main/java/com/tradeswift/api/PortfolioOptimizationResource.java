package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.tradeswift.math.PortfolioOptimizer;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.Map;

@Path("/api/experimental/portfolio-opt/optimize")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class PortfolioOptimizationResource {
    @POST
    public Response optimize(JsonNode body) {
        if (body == null || !body.isObject())
            return Response.status(422).entity(Map.of("detail", "request must be an object")).build();
        JsonNode matrix = body == null ? null : body.get("returns");
        if (matrix == null || !matrix.isArray() || matrix.isEmpty())
            return Response.status(422).entity(Map.of("detail", "returns must be a non-empty two-dimensional array")).build();
        double[][] returns = new double[matrix.size()][];
        for (int i = 0; i < matrix.size(); i++) {
            JsonNode row = matrix.get(i);
            if (!row.isArray() || row.isEmpty())
                return Response.status(422).entity(Map.of("detail", "returns rows must be non-empty arrays")).build();
            returns[i] = new double[row.size()];
            for (int j = 0; j < row.size(); j++) {
                if (!row.get(j).isNumber())
                    return Response.status(422).entity(Map.of("detail", "returns must contain only numbers")).build();
                returns[i][j] = row.get(j).asDouble();
            }
        }
        for (String field : new String[] {"metric", "direction", "algorithm"}) {
            if (body.has(field) && !body.get(field).isTextual())
                return Response.status(422).entity(Map.of("detail", field + " must be a string")).build();
        }
        if (body.has("seed") && (!body.get("seed").isIntegralNumber() || !body.get("seed").canConvertToLong()))
            return Response.status(422).entity(Map.of("detail", "seed must be an integer")).build();
        if (body.has("iterations") && (!body.get("iterations").isIntegralNumber() || !body.get("iterations").canConvertToInt()))
            return Response.status(422).entity(Map.of("detail", "iterations must be an integer")).build();
        try {
            String metric = body.path("metric").asText("sharpe");
            String direction = body.path("direction").asText("higher");
            String algorithm = body.path("algorithm").asText("random_search");
            long seed = body.path("seed").asLong(7);
            int iterations = body.path("iterations").asInt(4000);
            var result = PortfolioOptimizer.optimize(returns, metric, direction, algorithm, seed, iterations);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("weights", result.weights());
            response.put("metrics", result.metrics());
            response.put("objective", result.metrics().get(metric));
            response.put("n_eval", result.evaluations());
            response.put("history", result.history());
            return Response.ok(response).build();
        } catch (IllegalArgumentException | ArithmeticException ex) {
            return Response.status(422).entity(Map.of("detail", ex.getMessage())).build();
        }
    }
}
