package com.tradeswift.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.QueryParam;
import com.tradeswift.math.MarketSurface;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import java.net.URI;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class ReferenceResource {
    @Inject ObjectMapper mapper;

    @GET
    @Path("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @GET @Path("/portfolio/health")
    public Response portfolioHealth() { return stubResponse(); }
    @GET @Path("/research/health")
    public Response researchHealth() { return stubResponse(); }
    @GET @Path("/intelligence/health")
    public Response intelligenceHealth() { return stubResponse(); }
    @GET @Path("/execution/health")
    public Response executionHealth() { return stubResponse(); }
    private static Map<String,String> stubHealth() { return Map.of("status","stub"); }
    private static Response stubResponse() { return Response.ok(stubHealth()).type(MediaType.APPLICATION_JSON_TYPE).build(); }

    @GET
    @Path("/defaults")
    public Defaults defaults(@QueryParam("profile") String profile) {
        var tenors = "backend".equals(profile) ? MarketSurface.tenors() : MarketSurface.optionsTenors();
        return new Defaults(new Market(5.4, 0.105, 0.05, 42, 15.0),
                tenors.stream().map(MarketSurface.Tenor::name).toList());
    }

    @GET
    @Path("/evaluation/schema")
    public JsonNode strategySchema() throws IOException {
        return referenceJson("/strategy-schema.json");
    }

    @GET
    @Path("/portfolio-opt/catalog")
    public JsonNode portfolioCatalog() throws IOException {
        return referenceJson("/portfolio-catalog.json");
    }

    private JsonNode referenceJson(String path) throws IOException {
        try (InputStream input = ReferenceResource.class.getResourceAsStream(path)) {
            if (input == null) throw new IllegalStateException("reference resource is missing: " + path);
            return mapper.readTree(input);
        }
    }

    @Provider
    @PreMatching
    @Priority(Priorities.AUTHENTICATION)
    public static class ReferenceHttpFilter implements ContainerRequestFilter, ContainerResponseFilter {
        private static final Set<String> ORIGINS =
                Set.of("http://localhost:5173", "http://127.0.0.1:5173");
        private static final String METHODS = "DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT, QUERY";
        private static final Set<String> ALLOWED_METHODS =
                Set.of("DELETE", "GET", "HEAD", "OPTIONS", "PATCH", "POST", "PUT", "QUERY");
        private static final String PREFLIGHT_VARY =
                "Origin, Access-Control-Request-Method, Access-Control-Request-Headers, Access-Control-Request-Private-Network";

        @Override
        public void filter(ContainerRequestContext request) {
            String origin = request.getHeaderString("Origin");
            String method = request.getHeaderString("Access-Control-Request-Method");
            if ("OPTIONS".equals(request.getMethod()) && origin != null && method != null) {
                List<String> failures = new ArrayList<>();
                Response.ResponseBuilder response = Response.ok()
                        .type("text/plain; charset=utf-8")
                        .header(HttpHeaders.VARY, PREFLIGHT_VARY)
                        .header("Access-Control-Allow-Methods", METHODS)
                        .header("Access-Control-Max-Age", "600");
                if (ORIGINS.contains(origin)) {
                    response.header("Access-Control-Allow-Origin", origin);
                } else {
                    failures.add("origin");
                }
                if (!ALLOWED_METHODS.contains(method)) {
                    failures.add("method");
                }
                String headers = request.getHeaderString("Access-Control-Request-Headers");
                if (headers != null) {
                    response.header("Access-Control-Allow-Headers", headers);
                }
                if (request.getHeaderString("Access-Control-Request-Private-Network") != null) {
                    failures.add("private-network");
                }
                if (!failures.isEmpty()) {
                    response.status(400).entity("Disallowed CORS " + String.join(", ", failures));
                } else {
                    response.entity("OK");
                }
                request.abortWith(response.build());
                return;
            }

            String path = request.getUriInfo().getRequestUri().getRawPath();
            if (path.matches("^/api/data/(catalog|ingest/binance)/$")
                    || path.matches("^/api/data/dataset/[^/]+/[^/]+/$")
                    || path.matches("^/api/data/dataset/[^/]+/[^/]+/resource/[^/]+/preview/$")) {
                String url = request.getUriInfo().getRequestUri().toASCIIString();
                int query = url.indexOf('?');
                int slash = (query < 0 ? url.length() : query) - 1;
                request.abortWith(Response.status(307)
                        .location(URI.create(url.substring(0, slash) + url.substring(slash + 1)))
                        .build());
            } else if ("/api/health/".equals(path) || "/api/defaults/".equals(path)
                    || "/api/evaluation/evaluate/".equals(path) || "/api/surface/".equals(path)
                    || "/api/observed-vol/".equals(path) || "/api/evaluation/schema/".equals(path)
                    || "/api/evaluation/strategies/".equals(path) || "/api/portfolio-opt/catalog/".equals(path)
                    || "/api/portfolio-opt/assets/".equals(path) || "/api/evaluation/cvm-funds/".equals(path)
                    || "/api/evaluation/cvm-fund/".equals(path) || "/api/hedge-funds/aum-time-series/".equals(path)
                    || "/api/hedge-funds/fund-table/".equals(path)
                    || "/api/hedge-funds/top-quant-funds/".equals(path)
                    || "/api/hedge-funds/selected-quant-funds/".equals(path)
                    || "/api/hedge-funds/all-quant-funds/".equals(path)
                    || "/api/hedge-funds/industry-funds/".equals(path)
                    || "/api/valuation-credito/companies/".equals(path)
                    || "/api/valuation-credito/balance-sheet/".equals(path)
                    || "/api/setores/industria-fundos/aum-por-categoria/".equals(path)
                    || "/api/ibov/composition/".equals(path) || "/api/ibov/analytics/".equals(path)
                    || "/api/other-data/cvm-balancos/status/".equals(path)
                    || "/api/other-data/cvm-balancos/plan/".equals(path)
                    || "/api/other-data/cvm-balancos/pull/".equals(path)
                    || "/api/localvol/decompose/".equals(path) || "/api/greeks/".equals(path) || "/api/simulate/".equals(path) || "/api/price/".equals(path)
                    || "/api/binance/status/".equals(path) || "/api/binance/options/chain/".equals(path)
                    || "/api/binance/options/surface/".equals(path)
                    || "/api/binance/options/fit/".equals(path)
                    || "/api/binance/localvol/surface/".equals(path)
                    || "/api/binance/localvol/decompose/".equals(path)
                    || "/api/binance/simulate/".equals(path)
                    || "/api/experimental/portfolio-opt/optimize/".equals(path)) {
                String url = request.getUriInfo().getRequestUri().toASCIIString();
                int query = url.indexOf('?');
                int slash = (query < 0 ? url.length() : query) - 1;
                request.abortWith(Response.status(307)
                        .location(URI.create(url.substring(0, slash) + url.substring(slash + 1)))
                        .build());
            } else if ((Set.of("/api/health", "/api/defaults", "/api/evaluation/schema", "/api/evaluation/strategies",
                    "/api/evaluation/cvm-funds", "/api/evaluation/cvm-fund", "/api/hedge-funds/aum-time-series",
                    "/api/hedge-funds/fund-table", "/api/hedge-funds/top-quant-funds", "/api/hedge-funds/selected-quant-funds",
                    "/api/hedge-funds/all-quant-funds", "/api/hedge-funds/industry-funds", "/api/portfolio-opt/catalog",
                    "/api/portfolio-opt/assets", "/api/valuation-credito/companies", "/api/valuation-credito/balance-sheet",
                    "/api/setores/industria-fundos/aum-por-categoria", "/api/ibov/composition", "/api/ibov/analytics",
                    "/api/other-data/cvm-balancos/status", "/api/other-data/cvm-balancos/plan",
                    "/api/binance/status", "/api/binance/options/chain", "/api/binance/options/surface", "/api/binance/options/fit").contains(path)
                    && !"GET".equals(request.getMethod()))
                    || (Set.of("/api/experimental/portfolio-opt/optimize", "/api/evaluation/evaluate", "/api/surface",
                    "/api/observed-vol", "/api/interpolation", "/api/localvol/surface", "/api/localvol/decompose",
                    "/api/localvol/price", "/api/greeks", "/api/simulate", "/api/price", "/api/other-data/cvm-balancos/pull",
                    "/api/binance/localvol/surface", "/api/binance/localvol/decompose", "/api/binance/simulate").contains(path)
                    && !"POST".equals(request.getMethod()))) {
                request.abortWith(Response.status(405).header("Allow",
                        Set.of("/api/experimental/portfolio-opt/optimize", "/api/evaluation/evaluate", "/api/surface",
                                "/api/observed-vol", "/api/interpolation", "/api/localvol/surface", "/api/localvol/decompose",
                                "/api/localvol/price", "/api/greeks", "/api/simulate", "/api/price", "/api/other-data/cvm-balancos/pull",
                                "/api/binance/localvol/surface", "/api/binance/localvol/decompose", "/api/binance/simulate").contains(path) ? "POST" : "GET")
                        .type(MediaType.APPLICATION_JSON_TYPE)
                        .entity(Map.of("detail", "Method Not Allowed")).build());
            }
        }

        @Override
        public void filter(ContainerRequestContext request, ContainerResponseContext response) {
            if ("OPTIONS".equals(request.getMethod())
                    && request.getHeaderString("Origin") != null
                    && request.getHeaderString("Access-Control-Request-Method") != null) {
                return;
            }
            String origin = request.getHeaderString("Origin");
            if (origin != null && ORIGINS.contains(origin)) {
                response.getHeaders().putSingle("Access-Control-Allow-Origin", origin);
            }
            String path = request.getUriInfo().getRequestUri().getRawPath();
            if (("/api/health".equals(path) || "/api/defaults".equals(path))
                    && (response.getStatus() == 200 || response.getStatus() == 405)) {
                response.getHeaders().putSingle(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON);
            }
            response.getHeaders().add(HttpHeaders.VARY, "Origin");
        }
    }

    public record Defaults(Market market, List<String> tenors) {}

    public record Market(double spot, double rd, double rf, int seed,
                         @JsonProperty("noise_bps") double noiseBps) {}
}
