package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/api/portfolio-opt/optimize")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class PortfolioRunResource {
    private final PortfolioOptimizationResource delegate = new PortfolioOptimizationResource();

    @POST
    public Response optimize(JsonNode body) { return delegate.run(body); }
}
