package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PortfolioOptimizationResourceTest {
    @Test
    void optimizesCallerSuppliedReturnMatrix() throws Exception {
        var response = given().contentType("application/json")
                .body("""
                    {"returns":[[0.01,0.02],[-0.01,0.01],[0.02,-0.01],[0,0.03]],
                     "metric":"ann_return","direction":"higher","algorithm":"random_search",
                     "seed":42,"iterations":50}
                    """)
                .post("/api/experimental/portfolio-opt/optimize");
        assertEquals(200, response.statusCode());
        assertEquals(50, response.jsonPath().getInt("n_eval"));
        var weights = new ObjectMapper().readTree(response.asString()).path("weights");
        assertEquals(2, weights.size());
        assertTrue(Math.abs(weights.get(0).asDouble() + weights.get(1).asDouble() - 1.0) < 1e-12);
    }

    @Test
    void rejectsInvalidReturnMatrix() {
        assertEquals(422, given().contentType("application/json").body("{\"returns\":[]}")
                .post("/api/experimental/portfolio-opt/optimize").statusCode());
        var simulated = given().contentType("application/json")
                .body("{\"metric\":\"sharpe\",\"algorithms\":[\"equal_weight\"],\"seed\":7,\"n_assets\":3,\"n\":60}")
                .post("/api/portfolio-opt/optimize");
        assertEquals(200, simulated.statusCode());
        assertEquals("sharpe", simulated.jsonPath().getString("metric"));
        assertEquals(60, simulated.jsonPath().getList("dates").size());
        assertEquals(1, simulated.jsonPath().getInt("results[0].rank"));
        assertEquals(60, simulated.jsonPath().getList("results[0].equity").size());
        assertEquals(422, given().contentType("application/json")
                .body("{\"returns\":[[0.01],[0.02]],\"iterations\":\"bad\"}")
                .post("/api/experimental/portfolio-opt/optimize").statusCode());
    }

    @Test
    void simulatedEndpointOffersAllSixAlgorithmsByDefault() {
        var response = given().contentType("application/json")
                .body("{\"metric\":\"sharpe\",\"seed\":7,\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize");
        assertEquals(200, response.statusCode());
        assertEquals(6, response.jsonPath().getList("results").size());
        assertEquals("slsqp", response.jsonPath().getString("results[3].id"));
        assertEquals("differential_evolution", response.jsonPath().getString("results[4].id"));
        assertEquals(422, given().contentType("application/json")
                .body("{\"metric\":\"sharpe\",\"algorithms\":[\"equal_weight\"],\"n_assets\":2,\"n\":59}")
                .post("/api/portfolio-opt/optimize").statusCode());
        assertEquals(400, given().contentType("application/json")
                .body("{\"metric\":\"invalid\",\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize").statusCode());
        assertEquals(422, given().contentType("application/json")
                .body("{\"metric\":null,\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize").statusCode());
        var defaultDirection = given().contentType("application/json")
                .body("{\"metric\":\"ann_vol\",\"direction\":null,\"algorithms\":[\"equal_weight\"],\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize");
        assertEquals(200, defaultDirection.statusCode());
        assertEquals("lower", defaultDirection.jsonPath().getString("direction"));
        assertEquals(400, given().contentType("application/json")
                .body("{\"metric\":\"sharpe\",\"algorithms\":[\"unknown\"],\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize").statusCode());
        assertEquals(400, given().contentType("application/json")
                .body("{\"metric\":\"sharpe\",\"seed\":-1,\"algorithms\":[\"equal_weight\"],\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize").statusCode());
    }

    @Test
    void simulatedAnalyticalWeightsMatchPythonCovarianceFixture() {
        var response = given().contentType("application/json")
                .body("{\"metric\":\"sharpe\",\"algorithms\":[\"min_variance\",\"max_sharpe\"],\"seed\":7,\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize");
        assertEquals(200, response.statusCode());
        assertEquals(0.5423845880853169, response.jsonPath().getDouble("results[0].weights[0]"), 2e-6);
        assertEquals(0.3431956358295728, response.jsonPath().getDouble("results[1].weights[0]"), 2e-6);
    }

    @Test
    void simulatedDirichletSearchMatchesPythonSeededFixture() {
        var response = given().contentType("application/json")
                .body("{\"metric\":\"sharpe\",\"algorithms\":[\"random_search\"],\"seed\":7,\"n_assets\":2,\"n\":60}")
                .post("/api/portfolio-opt/optimize");
        assertEquals(200, response.statusCode());
        assertEquals(0.9999442042479625, response.jsonPath().getDouble("results[0].weights[0]"), 1e-8);
        assertEquals(-2.529136532503171, response.jsonPath().getDouble("results[0].objective"), 2e-7);
        assertEquals(4000, response.jsonPath().getInt("results[0].n_eval"));
    }

    @Test
    void routesExperimentalOptimizer() {
        var path = "/api/experimental/portfolio-opt/optimize";
        var redirect = given().redirects().follow(false).queryParam("x", "1")
                .post(path + "/");
        assertEquals(307, redirect.statusCode());
        assertTrue(redirect.header("Location").endsWith(path + "?x=1"));
        var method = given().get(path);
        assertEquals(405, method.statusCode());
        assertEquals("POST", method.header("Allow"));
    }
}
