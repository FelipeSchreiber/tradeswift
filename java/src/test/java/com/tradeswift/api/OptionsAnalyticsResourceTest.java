package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

@QuarkusTest
class OptionsAnalyticsResourceTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void interpolationReturnsFittedSlicesAndSurface() throws Exception {
        var response = given().contentType("application/json").body("{}").post("/api/interpolation");
        assertEquals(200, response.statusCode());
        var body = JSON.readTree(response.asString());
        assertEquals("3M", body.path("tenor").asText());
        assertEquals(9, body.path("market").size());
        assertEquals(160, body.at("/svi/curve").size());
        assertEquals(160, body.at("/sabr/curve").size());
        assertEquals(8, body.path("tenors").size());
        assertEquals(50, body.at("/surface/ks").size());
        var actual=JSON.createObjectNode();
        actual.put("tenor",body.path("tenor").asText()); actual.set("T",body.path("T")); actual.set("F",body.path("F"));
        actual.set("market",body.path("market")); actual.set("svi_rmse",body.at("/svi/rmse")); actual.set("svi_curve",body.at("/svi/curve"));
        actual.set("sabr_params",body.at("/sabr/params")); actual.set("sabr_rmse",body.at("/sabr/rmse")); actual.set("sabr_curve",body.at("/sabr/curve"));
        actual.set("surface",body.path("surface")); actual.set("tenors",body.path("tenors"));
        try (InputStream input=getClass().getResourceAsStream("/options-interpolation-default.json")) {
            assertPythonClose(JSON.readTree(input),actual,1e-5);
        }
    }

    @Test
    void localVolRoutesReturnGridAndDeterministicPrice() throws Exception {
        var surface = given().contentType("application/json").body("{}").post("/api/localvol/surface");
        assertEquals(200, surface.statusCode());
        var grid = JSON.readTree(surface.asString());
        assertEquals(45, grid.path("ks").size());
        assertEquals(35, grid.path("Ts").size());
        assertEquals(45, grid.at("/local/0").size());
        assertEquals(45, grid.at("/implied/34").size());
        assertEquals(.14041110135499868, grid.at("/local/17/22").asDouble(), 1e-4);
        assertEquals(.13059902441162763, grid.at("/implied/17/22").asDouble(), 1e-4);
        try (InputStream input=getClass().getResourceAsStream("/localvol-surface-default.json")) {
            var expected=JSON.readTree(input);
            assertPythonClose(expected.path("ks"),grid.path("ks"),1e-15);
            assertPythonClose(expected.path("Ts"),grid.path("Ts"),1e-15);
            assertPythonClose(expected.path("local"),grid.path("local"),2e-4);
            assertPythonClose(expected.path("implied"),grid.path("implied"),2e-4);
        }

        String request = "{\"n_paths\":128}";
        var first = given().contentType("application/json").body(request).post("/api/localvol/price");
        var second = given().contentType("application/json").body(request).post("/api/localvol/price");
        assertEquals(200, first.statusCode());
        assertEquals(first.jsonPath().getDouble("price"), second.jsonPath().getDouble("price"), 0);
        assertTrue(first.jsonPath().getDouble("stderr") >= 0);
        assertEquals(.20811512951789646, first.jsonPath().getDouble("price"), 2e-5);
        assertEquals(.02957412593902771, first.jsonPath().getDouble("stderr"), 1e-4);
    }

    private static void assertPythonClose(com.fasterxml.jackson.databind.JsonNode expected,
            com.fasterxml.jackson.databind.JsonNode actual, double tolerance) {
        if (expected.isNumber()) {
            assertTrue(actual.isNumber());
            assertTrue(Math.abs(expected.asDouble()-actual.asDouble())<=tolerance,
                    () -> expected+" != "+actual+" (tolerance "+tolerance+")");
        } else if (expected.isArray()) {
            assertTrue(actual.isArray()); assertEquals(expected.size(),actual.size());
            for(int i=0;i<expected.size();i++)assertPythonClose(expected.get(i),actual.get(i),tolerance);
        } else if (expected.isObject()) {
            assertTrue(actual.isObject());
            var fields=expected.fieldNames(); int count=0;
            while(fields.hasNext()){String key=fields.next();count++;assertPythonClose(expected.get(key),actual.get(key),tolerance);}
            assertEquals(count,actual.size());
        } else assertEquals(expected,actual);
    }
}
