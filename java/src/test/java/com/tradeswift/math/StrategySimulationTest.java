package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class StrategySimulationTest {
    @Test
    void matchesPythonSeededStrategyPaths() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream input = getClass().getResourceAsStream("/strategies-seed7.json")) {
            assertNotNull(input);
            JsonNode expected = mapper.readTree(input);
            JsonNode actual = mapper.valueToTree(StrategySimulation.generate(60, .12, .18, new NumpyRandom(7)));
            compare(expected, actual);
        }
        try (InputStream input = getClass().getResourceAsStream("/strategies-generated.json")) {
            assertNotNull(input);
            for (JsonNode sample : mapper.readTree(input)) {
                var actual = StrategySimulation.generate(sample.path("n").asInt(), sample.path("mu").asDouble(),
                        sample.path("sigma").asDouble(), new NumpyRandom(sample.path("seed").asLong()));
                compare(sample.path("strategies"), mapper.valueToTree(actual));
            }
        }
    }

    private static void compare(JsonNode expected, JsonNode actual) {
        assertEquals(3, actual.size());
        for (int i = 0; i < 3; i++) {
            for (String field : new String[] {"id", "name", "model", "description", "params"})
                assertEquals(expected.get(i).get(field), actual.get(i).get(field), field);
            assertEquals(expected.get(i).path("returns").size(), actual.get(i).path("returns").size());
            for (int j = 0; j < expected.get(i).path("returns").size(); j++) {
                var e = expected.get(i).path("returns").get(j);
                var a = actual.get(i).path("returns").get(j);
                assertEquals(e.path("date"), a.path("date"));
                assertEquals(e.path("return").asDouble(), a.path("return").asDouble(), 1e-14,
                        "strategy " + i + " day " + j);
            }
        }
    }
}
