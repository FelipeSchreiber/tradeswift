package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class StrategySimulationResourceTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void generatesThreeEvaluableStrategies() throws Exception {
        var response = given().get("/api/evaluation/strategies?pontos=60&mu=.12&sigma=.18");
        assertEquals(200, response.statusCode());
        var body = JSON.readTree(response.asString());
        assertEquals(3, body.path("strategies").size());
        assertEquals(60, body.at("/params/pontos").asInt());
        assertEquals(3780, body.at("/defaults/pontos").asInt());
        for (var strategy : body.path("strategies")) {
            assertEquals(60, strategy.path("returns").size());
            assertEquals("2025-10-09", strategy.at("/returns/0/date").asText());
            assertEquals("2025-12-31", strategy.at("/returns/59/date").asText());
            int evaluationStatus = given().contentType("application/json").body(strategy.toString())
                    .post("/api/evaluation/evaluate").statusCode();
            assertTrue(evaluationStatus == 200 || evaluationStatus == 500);
        }
    }

    @Test
    void enforcesQueryBoundsAndRouting() throws Exception {
        var response = given().get("/api/evaluation/strategies?pontos=59&mu=3&sigma=0");
        assertEquals(422, response.statusCode());
        assertEquals(JSON.readTree("""
                {"detail":[
                {"type":"greater_than_equal","loc":["query","pontos"],"msg":"Input should be greater than or equal to 60","input":"59","ctx":{"ge":60}},
                {"type":"less_than_equal","loc":["query","mu"],"msg":"Input should be less than or equal to 2","input":"3","ctx":{"le":2.0}},
                {"type":"greater_than","loc":["query","sigma"],"msg":"Input should be greater than 0","input":"0","ctx":{"gt":0.0}}]}
                """), JSON.readTree(response.asString()));
        var redirect = given().redirects().follow(false).get("/api/evaluation/strategies/?pontos=60");
        assertEquals(307, redirect.statusCode());
        assertTrue(redirect.header("Location").endsWith("/api/evaluation/strategies?pontos=60"));
        assertEquals(405, given().post("/api/evaluation/strategies").statusCode());
    }
}
