package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class PortfolioAssetsTest {
    @Test
    void matchesPythonSeededAssets() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream input = getClass().getResourceAsStream("/portfolio-assets-reference.json")) {
            assertNotNull(input);
            for (JsonNode sample : mapper.readTree(input)) {
                var result = PortfolioAssets.generate(new BigInteger(sample.path("seed").asText()),
                        sample.path("n_assets").asInt(), sample.path("n").asInt());
                JsonNode expected = sample.path("result");
                assertEquals(expected.path("dates"), mapper.valueToTree(result.dates()));
                assertEquals(expected.path("assets").size(), result.assets().size());
                for (int i = 0; i < result.assets().size(); i++) {
                    JsonNode asset = mapper.valueToTree(result.assets().get(i)), reference = expected.path("assets").get(i);
                    assertEquals(reference.path("id"), asset.path("id"));
                    assertEquals(reference.path("name"), asset.path("name"));
                    for (String key : new String[] {"ann_return", "ann_vol", "sharpe", "beta"})
                        assertEquals(reference.path(key).asDouble(), asset.path(key).asDouble(), 1e-10, key);
                }
                assertEquals(sample.path("n").asInt(), result.returns().length);
                assertTrue(result.returns().length == 0
                        || result.returns()[0].length == sample.path("n_assets").asInt());
            }
        }
    }
}
