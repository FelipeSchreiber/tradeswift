package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PortfolioOptimizationResourceTest {
    @Test
    void optimizesCallerSuppliedReturnMatrix() {
        var response = given().contentType("application/json")
                .body("""
                    {"returns":[[0.01,0.02],[-0.01,0.01],[0.02,-0.01],[0,0.03]],
                     "metric":"ann_return","direction":"higher","algorithm":"random_search",
                     "seed":42,"iterations":50}
                    """)
                .post("/api/portfolio-opt/optimize");
        assertEquals(200, response.statusCode());
        assertEquals(51, response.jsonPath().getInt("n_eval"));
        var weights = response.jsonPath().getList("weights", Double.class);
        assertEquals(2, weights.size());
        assertTrue(Math.abs(weights.get(0) + weights.get(1) - 1.0) < 1e-12);
    }

    @Test
    void rejectsInvalidReturnMatrix() {
        assertEquals(422, given().contentType("application/json").body("{\"returns\":[]}")
                .post("/api/portfolio-opt/optimize").statusCode());
    }
}
