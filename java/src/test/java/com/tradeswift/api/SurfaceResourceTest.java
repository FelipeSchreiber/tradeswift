package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

@QuarkusTest
class SurfaceResourceTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void matchesOriginalDefaultAndNoiselessSurface() throws Exception {
        compare("surface-default.json", "{}");
        compare("surface-noiseless.json", """
                {"spot":6.1,"rd":0.08,"rf":0.03,"seed":7,"noise_bps":0}
                """);
    }

    @Test
    void validatesFieldsAndPreservesRouting() throws Exception {
        var invalid = given().contentType("application/json")
                .body("{\"spot\":\"bad\",\"seed\":1.2,\"noise_bps\":null}")
                .post("/api/surface");
        assertEquals(422, invalid.statusCode());
        var errors = JSON.readTree(invalid.asString()).path("detail");
        assertEquals("float_parsing", errors.get(0).path("type").asText());
        assertEquals("int_from_float", errors.get(1).path("type").asText());
        assertEquals("float_type", errors.get(2).path("type").asText());
        assertEquals(500, given().contentType("application/json").body("{\"noise_bps\":-1}")
                .post("/api/surface").statusCode());
        assertEquals(500, given().contentType("application/json").body("{\"spot\":1e305,\"noise_bps\":0}")
                .post("/api/surface").statusCode());
        var wrongMethod = given().get("/api/surface");
        assertEquals(405, wrongMethod.statusCode());
        assertEquals("POST", wrongMethod.header("Allow"));
        var redirect = given().redirects().follow(false).post("/api/surface/?x=1");
        assertEquals(307, redirect.statusCode());
        assertTrue(redirect.header("Location").endsWith("/api/surface?x=1"));
    }

    @Test
    void acceptsLargeSeed() throws Exception {
        var response = given().contentType("application/json")
                .body("{\"seed\":340282366920938463463374607431768211456}").post("/api/surface");
        assertEquals(200, response.statusCode());
        var body = JSON.readTree(response.asString());
        assertEquals(.09363389537013134, body.at("/z/0/0").asDouble(), 1e-13);
        assertEquals(8, body.path("z").size());
        assertTrue(Double.isFinite(body.at("/z/7/8").asDouble()));
    }

    private static void compare(String resource, String body) throws Exception {
        try (InputStream input = SurfaceResourceTest.class.getResourceAsStream("/" + resource)) {
            assertNotNull(input);
            var response = given().contentType("application/json").body(body).post("/api/surface");
            assertEquals(200, response.statusCode());
            EvaluationResourceTest.compare(JSON.readTree(input), JSON.readTree(response.asString()), resource);
        }
    }
}
