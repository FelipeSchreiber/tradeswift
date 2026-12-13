package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.tradeswift.math.PortfolioOptimizer;
import com.tradeswift.math.PortfolioAssets;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;

@Path("/api/experimental/portfolio-opt/optimize")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class PortfolioOptimizationResource {
    /** Python-compatible orchestration contract for the algorithms implemented in Java. */
    public Response run(JsonNode body) {
        if (body == null || !body.isObject())
            return Response.status(422).entity(Map.of("detail", "request must be an object")).build();
        try {
            JsonNode metricNode = body.get("metric");
            if (metricNode != null && metricNode.isNull())
                return Response.status(422).entity(Map.of("detail", "metric must be a string")).build();
            for (String field : List.of("metric", "direction")) {
                JsonNode value = body.get(field);
                if (value != null && !value.isNull() && !value.isTextual())
                    return Response.status(422).entity(Map.of("detail", field + " must be a string")).build();
            }
            for (String field : List.of("seed", "n_assets", "n")) {
                JsonNode value = body.get(field);
                if (value != null && (!value.isIntegralNumber() || !value.canConvertToLong()))
                    return Response.status(422).entity(Map.of("detail", field + " must be an integer")).build();
            }
            String metric = body.path("metric").asText("sharpe");
            JsonNode directionNode = body.get("direction");
            String direction = directionNode == null || directionNode.isNull()
                    ? defaultDirection(metric) : directionNode.asText();
            long seed = body.path("seed").asLong(7);
            int nAssets = body.path("n_assets").asInt(30), n = body.path("n").asInt(756);
            if (nAssets < 2 || nAssets > 100 || n < 60 || n > 2520)
                return Response.status(422).entity(Map.of("detail", "n_assets must be between 2 and 100 and n between 60 and 2520")).build();
            if (seed < 0)
                return Response.status(400).entity(Map.of("detail", "seed must be non-negative")).build();
            if (!PortfolioOptimizer.metricIds().contains(metric))
                return Response.status(400).entity(Map.of("detail", "métrica desconhecida: " + metric)).build();
            if (!direction.equals("higher") && !direction.equals("lower"))
                return Response.status(400).entity(Map.of("detail", "sentido inválido: " + direction)).build();
            List<String> algorithms = new ArrayList<>();
            JsonNode requested = body.get("algorithms");
            if (requested == null || requested.isNull() || requested.isEmpty())
                algorithms.addAll(List.of("equal_weight", "min_variance", "max_sharpe", "slsqp", "differential_evolution", "random_search"));
            else {
                if (!requested.isArray())
                    return Response.status(422).entity(Map.of("detail", "algorithms must be an array of strings")).build();
                for (JsonNode algorithm : requested) {
                    if (!algorithm.isTextual())
                        return Response.status(422).entity(Map.of("detail", "algorithms must contain strings")).build();
                    algorithms.add(algorithm.asText());
                }
            }
            List<String> supported = List.of("equal_weight", "min_variance", "max_sharpe", "slsqp", "differential_evolution", "random_search");
            for (String algorithm : algorithms) if (!supported.contains(algorithm))
                return Response.status(400).entity(Map.of("detail", "algoritmo(s) desconhecido(s): [" + algorithm + "]")).build();
            var sim = PortfolioAssets.generate(java.math.BigInteger.valueOf(seed), nAssets, n);
            List<Map<String,Object>> results = new ArrayList<>();
            for (String algorithm : algorithms) {
                long started = System.nanoTime();
                var result = PortfolioOptimizer.optimize(sim.returns(), metric, direction, algorithm, seed + 101, 4000);
                double[] weights = result.weights(), equity = new double[n], drawdown = new double[n];
                double capital=1, peak=1;
                for (int i=0;i<n;i++) { double daily=0; for(int j=0;j<nAssets;j++) daily += sim.returns()[i][j]*weights[j]; capital *= 1 + daily; equity[i]=capital; peak=Math.max(peak,capital); drawdown[i]=capital/peak-1; }
                List<Map<String,Object>> top = new ArrayList<>();
                for(int j=0;j<nAssets;j++) if(weights[j]>1e-4) top.add(Map.of("id",j,"name",sim.assets().get(j).get("name"),"weight",weights[j]));
                top.sort(Comparator.comparingDouble((Map<String,Object> x)->(double)x.get("weight")).reversed());
                if(top.size()>8) top=top.subList(0,8);
                Map<String,Object> item=new LinkedHashMap<>();
                item.put("id",algorithm); item.put("name",algorithmLabel(algorithm)); item.put("weights",weights); item.put("top_weights",top);
                item.put("objective",result.metrics().get(metric)); item.put("metrics",result.metrics()); item.put("equity",equity); item.put("drawdown",drawdown);
                item.put("history",result.history()); item.put("n_eval",result.evaluations()); item.put("seconds",(System.nanoTime()-started)/1e9);
                results.add(item);
            }
            List<Integer> order=new ArrayList<>(); for(int i=0;i<results.size();i++)order.add(i);
            order.sort((a,b)->Double.compare((double)results.get(b).get("objective"),(double)results.get(a).get("objective"))*(direction.equals("higher")?1:-1));
            for(int i=0;i<order.size();i++) results.get(order.get(i)).put("rank",i+1);
            Map<String,Object> out=new LinkedHashMap<>(); out.put("metric",metric); out.put("metric_label",metricLabel(metric)); out.put("direction",direction);
            out.put("dates",sim.dates()); out.put("assets",sim.assets()); out.put("n_assets",nAssets); out.put("n_days",n); out.put("results",results);
            return Response.ok(out).build();
        } catch (IllegalArgumentException | ArithmeticException ex) { return Response.status(422).entity(Map.of("detail",ex.getMessage())).build(); }
    }
    private static String defaultDirection(String m) { return SetHolder.LOWER.contains(m)?"lower":"higher"; }
    private static String metricLabel(String m) { return Map.ofEntries(Map.entry("sharpe","Sharpe"),Map.entry("sortino","Sortino"),Map.entry("calmar","Calmar"),Map.entry("ann_return","Retorno a.a."),Map.entry("total_return","Retorno total"),Map.entry("hit_ratio","Hit ratio"),Map.entry("ann_vol","Vol a.a."),Map.entry("max_drawdown","Max Drawdown"),Map.entry("mdd_vol","MoV (DD/vol)"),Map.entry("var","VaR 95%"),Map.entry("cvar","CVaR 95%"),Map.entry("worst","Pior retorno")).get(m); }
    private static String algorithmLabel(String m) { return Map.of("equal_weight","Pesos iguais (1/N, baseline)","min_variance","Mín. Variância (analítico)","max_sharpe","Máx. Sharpe / tangência (analítico)","random_search","Busca aleatória (Monte Carlo)","slsqp","SLSQP (SQP, gradiente + restrição)","differential_evolution","Evolução Diferencial (global)").getOrDefault(m,m); }
    private static final class SetHolder { static final java.util.Set<String> LOWER=java.util.Set.of("ann_vol","mdd_vol"); }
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
