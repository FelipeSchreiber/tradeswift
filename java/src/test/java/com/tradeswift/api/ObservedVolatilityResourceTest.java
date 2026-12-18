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
class ObservedVolatilityResourceTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void matchesOriginalObservedSurfaces() throws Exception {
        compare("observed-default.json", "{}");
        compare("observed-custom.json", """
                {"spot":6.1,"rd":0.08,"rf":0.03,"seed":7,"noise_bps":37}
                """);
    }

    @Test
    void validationAndRoutingFollowOriginal() throws Exception {
        var invalid = given().contentType("application/json").body("{\"spot\":\"bad\"}")
                .post("/api/observed-vol");
        assertEquals(422, invalid.statusCode());
        assertEquals("float_parsing", JSON.readTree(invalid.asString()).at("/detail/0/type").asText());
        for (String body : new String[] {"{\"noise_bps\":-1}", "{\"seed\":-2}", "{\"spot\":0}"}) {
            assertEquals(500, given().contentType("application/json").body(body).post("/api/observed-vol").statusCode());
        }
        assertEquals(200, given().contentType("application/json").body("{\"seed\":-1}")
                .post("/api/observed-vol").statusCode());
        var method = given().get("/api/observed-vol");
        assertEquals(405, method.statusCode());
        assertEquals("POST", method.header("Allow"));
        var redirect = given().redirects().follow(false).post("/api/observed-vol/?x=1");
        assertEquals(307, redirect.statusCode());
        assertTrue(redirect.header("Location").endsWith("/api/observed-vol?x=1"));
    }

    private static void compare(String resource, String body) throws Exception {
        try (InputStream input = ObservedVolatilityResourceTest.class.getResourceAsStream("/" + resource)) {
            assertNotNull(input);
            var response = given().contentType("application/json").body(body).post("/api/observed-vol");
            assertEquals(200, response.statusCode());
            EvaluationResourceTest.compare(JSON.readTree(input), JSON.readTree(response.asString()), resource);
        }
    }
}
