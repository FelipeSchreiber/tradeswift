package com.tradeswift.api;

import com.tradeswift.math.PortfolioAssets;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jboss.logging.Logger;

@Path("/api/portfolio-opt/assets")
@Produces(MediaType.APPLICATION_JSON)
public class PortfolioAssetsResource {
    private static final Logger LOG = Logger.getLogger(PortfolioAssetsResource.class);
    @Context UriInfo uri;

    @GET
    public Response assets() {
        List<Map<String, Object>> errors = new ArrayList<>();
        BigInteger seed = QueryParameters.integer("seed", QueryParameters.last(uri, "seed"), 7, errors);
        BigInteger nAssets = QueryParameters.integer("n_assets", QueryParameters.last(uri, "n_assets"), 30, errors);
        BigInteger n = QueryParameters.integer("n", QueryParameters.last(uri, "n"), 756, errors);
        if (!errors.isEmpty()) return Response.status(422).entity(Map.of("detail", errors)).build();
        try {
            var result = PortfolioAssets.generate(seed, nAssets.intValueExact(), n.intValueExact());
            return Response.ok(Map.of("dates", result.dates(), "assets", result.assets())).build();
        } catch (IllegalArgumentException | ArithmeticException ex) {
            LOG.error("Portfolio simulation failed", ex);
            return Response.serverError().type(MediaType.TEXT_PLAIN_TYPE).entity("Internal Server Error").build();
        }
    }
}
