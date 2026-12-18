package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

@QuarkusTest
class EvaluationResourceTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void exposesStrategySchemaAndRouting() throws Exception {
        Response response = given().get("/api/evaluation/schema");
        assertEquals(200, response.statusCode());
        JsonNode schema = JSON.readTree(response.asString());
        assertEquals("StrategyObject", schema.path("title").asText());
        assertEquals(2, schema.at("/properties/returns/minItems").asInt());
        assertEquals("number", schema.at("/$defs/ReturnPoint/properties/return/type").asText());
        Response method = given().post("/api/evaluation/schema");
        assertEquals(405, method.statusCode());
        assertEquals("GET", method.header("Allow"));
        Response redirect = given().redirects().follow(false).get("/api/evaluation/schema/?x=1");
        assertEquals(307, redirect.statusCode());
        assertTrue(redirect.header("Location").endsWith("/api/evaluation/schema?x=1"));
    }

    @Test
    void originalCapturedFixtures() throws Exception {
        for (String name : List.of("valid", "missing-model", "single-point", "minus-one", "duplicate-date", "extra-field")) {
            check(read("evaluation-" + name + ".json"), name);
        }
    }

    @Test
    void originalAdditionalCases() throws Exception {
        for (JsonNode fixture : read("evaluation-generated.json")) check(fixture, fixture.path("name").asText());
        for (JsonNode fixture : read("evaluation-seeded.json")) check(fixture, fixture.path("name").asText());
        for (JsonNode fixture : read("evaluation-validation.json")) check(fixture, fixture.path("name").asText());
    }

    @Test
    void malformedAndMissingBodiesAndRouting() throws Exception {
        Response empty = given().contentType("application/json").body("").post("/api/evaluation/evaluate");
        assertEquals(422, empty.statusCode());
        assertEquals("missing", JSON.readTree(empty.asString()).at("/detail/0/type").asText());
        Response malformed = given().contentType("application/json").body("{").post("/api/evaluation/evaluate");
        assertEquals(422, malformed.statusCode());
        assertEquals(JSON.readTree("{\"detail\":[{\"type\":\"json_invalid\",\"loc\":[\"body\",1],\"msg\":\"JSON decode error\",\"input\":{},\"ctx\":{\"error\":\"Expecting property name enclosed in double quotes\"}}]}"),
                JSON.readTree(malformed.asString()));
        for (String[] sample : new String[][] {
                {"{\"id\": }", "7", "Expecting value"},
                {"garbage", "0", "Expecting value"},
                {"{\"id\":\"a\",}", "10", "Expecting property name enclosed in double quotes"},
                {"   ", "3", "Expecting value"},
                {"{} {}", "3", "Extra data"},
                {"{\"id\":\"unterminated", "6", "Unterminated string starting at"},
                {"{\"a\":1", "6", "Expecting ',' delimiter"},
                {"{\"foo\" 1}", "7", "Expecting ':' delimiter"},
                {"{\"x\":1 \"y\":2}", "7", "Expecting ',' delimiter"},
                {"{\"x\":1,", "7", "Expecting property name enclosed in double quotes"},
                {"[1,]", "3", "Expecting value"}
        }) {
            Response invalid = given().contentType("application/json").body(sample[0]).post("/api/evaluation/evaluate");
            JsonNode detail = JSON.readTree(invalid.asString()).at("/detail/0");
            assertEquals(422, invalid.statusCode());
            assertEquals("json_invalid", detail.path("type").asText(), sample[0]);
            assertEquals(Integer.parseInt(sample[1]), detail.at("/loc/1").asInt(), sample[0]);
            assertEquals(sample[2], detail.at("/ctx/error").asText(), sample[0]);
        }
        Response nullBody = given().contentType("application/json").body("null").post("/api/evaluation/evaluate");
        assertEquals("model_attributes_type", JSON.readTree(nullBody.asString()).at("/detail/0/type").asText());
        Response nonfinite = given().contentType("application/json").body("NaN").post("/api/evaluation/evaluate");
        assertEquals(500, nonfinite.statusCode());
        assertEquals("Internal Server Error", nonfinite.asString());
        Response method = given().get("/api/evaluation/evaluate");
        assertEquals(405, method.statusCode());
        assertEquals("POST", method.header("Allow"));
        assertEquals(JSON.readTree("{\"detail\":\"Method Not Allowed\"}"), JSON.readTree(method.asString()));
        Response redirect = given().redirects().follow(false).post("/api/evaluation/evaluate/?x=1");
        assertEquals(307, redirect.statusCode());
        assertTrue(redirect.header("Location").endsWith("/api/evaluation/evaluate?x=1"));
    }

    @Test
    void validatesNestedFieldsAndAlias() throws Exception {
        String invalid = """
                {"id":"i","name":"n","model":"m","returns":[
                {"date":"2024-01-01","ret":-0.01,"extra":1},
                {"date":"2024-01-02","return":0.01}]}
                """;
        Response response = given().contentType("application/json").body(invalid).post("/api/evaluation/evaluate");
        assertEquals(422, response.statusCode());
        JsonNode error = JSON.readTree(response.asString()).path("detail").get(0);
        assertEquals("extra_forbidden", error.path("type").asText());
        assertEquals(JSON.readTree("[\"body\",\"returns\",0,\"extra\"]"), error.path("loc"));
        assertEquals(1, error.path("input").asInt());
        response = given().contentType("application/json").body(invalid.replace(",\"extra\":1", "")).post("/api/evaluation/evaluate");
        assertEquals(200, response.statusCode());
    }

    private static JsonNode read(String resource) throws Exception {
        try (InputStream input = EvaluationResourceTest.class.getResourceAsStream("/" + resource)) {
            assertNotNull(input, resource);
            return JSON.readTree(input);
        }
    }

    private static void check(JsonNode fixture, String name) throws Exception {
        Response response = given().contentType("application/json").body(fixture.get("input").toString())
                .post("/api/evaluation/evaluate");
        assertEquals(fixture.get("status").asInt(), response.statusCode(), name + ": " + response.asString());
        if (response.statusCode() == 500) assertEquals(fixture.get("body").asText(), response.asString(), name);
        else compare(fixture.get("body"), JSON.readTree(response.asString()), name);
    }

    static void compare(JsonNode expected, JsonNode actual, String path) {
        if (expected.isNumber()) {
            assertTrue(actual.isNumber(), path + " expected numeric, got " + actual);
            double e = expected.doubleValue(), a = actual.doubleValue();
            assertEquals(e, a, Math.max(1e-10, Math.abs(e) * 1e-10), path);
        } else if (expected.isObject()) {
            assertTrue(actual.isObject(), path);
            assertEquals(expected.size(), actual.size(), path + " fields");
            expected.fields().forEachRemaining(e -> {
                assertTrue(actual.has(e.getKey()), path + "." + e.getKey());
                compare(e.getValue(), actual.get(e.getKey()), path + "." + e.getKey());
            });
        } else if (expected.isArray()) {
            assertTrue(actual.isArray(), path);
            assertEquals(expected.size(), actual.size(), path + " length");
            for (int i = 0; i < expected.size(); i++) compare(expected.get(i), actual.get(i), path + "[" + i + "]");
        } else assertEquals(expected, actual, path);
    }
}
