package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ReferenceEndpointsTest {
    @Inject
    ObjectMapper mapper;

    @Test
    void healthMatchesBothOriginalEntryPoints() throws Exception {
        assertResponse("/api/health", """
                {"status":"ok"}
                """);
    }

    @Test
    void mountedDomainRoutersExposeTheirStubHealth() throws Exception {
        for (String route : List.of("portfolio", "research", "intelligence", "execution")) {
            assertResponse("/api/" + route + "/health", """
                    {"status":"stub"}
                    """);
        }
    }

    @Test
    void defaultsMatchOriginalMarketAndOrderedTenors() throws Exception {
        assertResponse("/api/defaults", """
                {"market":{"spot":5.4,"rd":0.105,"rf":0.05,"seed":42,"noise_bps":15.0},
                 "tenors":["1W","2W","1M","2M","3M","6M","9M","1Y"]}
                """);
    }

    @Test
    void portfolioCatalogAndRouting() throws Exception {
        Response response = given().get("/api/portfolio-opt/catalog");
        assertEquals(200, response.statusCode());
        JsonNode catalog = mapper.readTree(response.asString());
        assertEquals(12, catalog.path("metrics").size());
        assertEquals(6, catalog.path("algorithms").size());
        assertEquals("sharpe", catalog.at("/metrics/0/id").asText());
        assertEquals("equal_weight", catalog.at("/algorithms/0/id").asText());
        assertEquals(405, given().post("/api/portfolio-opt/catalog").statusCode());
        assertEquals(307, given().redirects().follow(false).get("/api/portfolio-opt/catalog/").statusCode());
    }

    @Test
    void allowedFrontendOriginReceivesCorsHeader() {
        for (String origin : List.of("http://localhost:5173", "http://127.0.0.1:5173")) {
            given().header("Origin", origin)
                    .when().get("/api/defaults")
                    .then().statusCode(200)
                    .header("Access-Control-Allow-Origin", origin)
                    .header("Access-Control-Allow-Credentials", nullValue())
                    .header("Vary", containsString("Origin"));
        }
    }

    @Test
    void preflightMatchesOriginalForBothFrontendOrigins() {
        for (String origin : List.of("http://localhost:5173", "http://127.0.0.1:5173")) {
            Response response = preflight(origin, "POST", "content-type, x-demo");
            response.then().statusCode(200)
                    .contentType("text/plain; charset=utf-8")
                    .header("Access-Control-Allow-Origin", origin)
                    .header("Access-Control-Allow-Methods", "DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT, QUERY")
                    .header("Access-Control-Max-Age", "600")
                    .header("Access-Control-Allow-Headers", "content-type, x-demo")
                    .header("Access-Control-Allow-Credentials", nullValue())
                    .header("Vary", "Origin, Access-Control-Request-Method, Access-Control-Request-Headers, Access-Control-Request-Private-Network");
            assertEquals("OK", response.asString());
        }
    }

    @Test
    void deniedOriginsDoNotReceiveCorsAuthorization() {
        String origin = "https://evil.example";
        given().header("Origin", origin).when().get("/api/health").then()
                .statusCode(200).header("Access-Control-Allow-Origin", nullValue())
                .header("Access-Control-Allow-Credentials", nullValue())
                .header("Vary", containsString("Origin"));
        Response response = preflight(origin, "POST", "content-type");
        response.then().statusCode(400)
                .header("Access-Control-Allow-Origin", nullValue())
                .header("Access-Control-Allow-Headers", "content-type")
                .header("Access-Control-Allow-Credentials", nullValue());
        assertEquals("Disallowed CORS origin", response.asString());
    }

    @Test
    void preflightRejectsUnknownMethodsAndPrivateNetwork() {
        Response response = given().header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "OTHER")
                .header("Access-Control-Request-Private-Network", "true")
                .when().options("/api/health");
        response.then().statusCode(400)
                .header("Access-Control-Allow-Origin", "http://localhost:5173")
                .header("Access-Control-Allow-Private-Network", nullValue());
        assertEquals("Disallowed CORS method, private-network", response.asString());
    }

    @Test
    void trailingSlashRedirectPreservesQuery() {
        for (String path : List.of("health", "defaults")) {
            Response response = given().redirects().follow(false)
                    .when().get("/api/" + path + "/?test=1");
            response.then().statusCode(307);
            URI location = URI.create(response.header("Location"));
            assertEquals("/api/" + path, location.getRawPath());
            assertEquals("test=1", location.getRawQuery());
            assertEquals("", response.asString());
        }
    }

    @Test
    void postToHealthReturnsOriginalMethodNotAllowedResponse() throws Exception {
        Response response = given().when().post("/api/health");
        response.then().statusCode(405)
                .header("Content-Type", "application/json")
                .header("Allow", "GET");
        assertEquals(mapper.readTree("{\"detail\":\"Method Not Allowed\"}"),
                mapper.readTree(response.asString()));
    }

    @Test
    void legacyPriceRouteMatchesThePythonApiMethods() {
        given().contentType("application/json").body("{\"n_paths\":2}")
                .when().post("/api/price").then().statusCode(200)
                .body("style", org.hamcrest.Matchers.equalTo("european"));
        given().when().get("/api/price").then().statusCode(405)
                .header("Allow", org.hamcrest.Matchers.containsString("POST"));
    }

    private Response preflight(String origin, String method, String headers) {
        return given().header("Origin", origin)
                .header("Access-Control-Request-Method", method)
                .header("Access-Control-Request-Headers", headers)
                .when().options("/api/health");
    }

    private void assertResponse(String path, String expected) throws Exception {
        Response response = given().when().get(path);
        response.then().statusCode(200).header("Content-Type", "application/json");
        JsonNode actual = mapper.readTree(response.asString());
        assertEquals(mapper.readTree(expected), actual);
    }
}
