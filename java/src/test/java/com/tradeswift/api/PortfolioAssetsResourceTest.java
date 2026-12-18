package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PortfolioAssetsResourceTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void matchesPythonAssets() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/portfolio-assets-reference.json")) {
            assertNotNull(input);
            for (JsonNode sample : JSON.readTree(input)) {
                var response = given().get("/api/portfolio-opt/assets?seed=" + sample.path("seed").asText()
                        + "&n_assets=" + sample.path("n_assets").asText() + "&n=" + sample.path("n").asText());
                assertEquals(200, response.statusCode());
                EvaluationResourceTest.compare(sample.path("result"), JSON.readTree(response.asString()), "assets");
            }
        }
    }

    @Test
    void validatesInputsAndRouting() throws Exception {
        var response = given().get("/api/portfolio-opt/assets?n=abc&n_assets=x&seed=foo");
        assertEquals(422, response.statusCode());
        var errors = JSON.readTree(response.asString()).path("detail");
        assertEquals("seed", errors.get(0).at("/loc/1").asText());
        assertEquals("n_assets", errors.get(1).at("/loc/1").asText());
        assertEquals("n", errors.get(2).at("/loc/1").asText());
        for (String query : new String[] {"n_assets=2&n=0", "seed=-1", "n_assets=-1",
                "n_assets=100000&n=100000"}) {
            assertEquals(500, given().get("/api/portfolio-opt/assets?" + query).statusCode());
        }
        response = given().get("/api/portfolio-opt/assets?n_assets=0&n=0");
        assertEquals(200, response.statusCode());
        assertEquals(JSON.readTree("{\"dates\":[],\"assets\":[]}"), JSON.readTree(response.asString()));
        assertEquals(405, given().post("/api/portfolio-opt/assets").statusCode());
        response = given().redirects().follow(false).get("/api/portfolio-opt/assets/?seed=7");
        assertEquals(307, response.statusCode());
        assertTrue(response.header("Location").endsWith("/api/portfolio-opt/assets?seed=7"));
    }
}
