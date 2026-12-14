package com.tradeswift.forecast;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ForecastSideTest {
    @Test void matchesSklearnFoldScoresAndOutOfFoldPredictions(@TempDir Path output) throws Exception {
        Path inputs = Path.of("tests/fixtures/forecast-side");
        var data = ForecastSide.load(inputs, "di", true);
        assertEquals(71, data.dates().size());
        var scores = ForecastSide.forecast(data, output, "di", 7);
        var json = new ObjectMapper();
        assertEquals(json.readTree(inputs.resolve("expected/scores.json").toFile()), json.valueToTree(scores));
        assertEquals(-1L, Files.mismatch(inputs.resolve("expected/market_forecast_di.csv"),
                output.resolve("market_forecast_di.csv")));
        assertTrue(Files.size(output.resolve("model_di.ubj")) > 0);
    }

    @Test void rejectsConstantFeatures(@TempDir Path root) throws Exception {
        Files.writeString(Files.createDirectories(root.resolve("gathered_data")).resolve("di_x_data.csv"),
                "date,price\n2025-01-01,1\n2025-01-02,1\n");
        Files.writeString(Files.createDirectories(root.resolve("price_data")).resolve("returns_data_di.csv"),
                "date,return\n2025-01-01,1\n2025-01-02,-1\n");
        var error = assertThrows(IllegalArgumentException.class, () -> ForecastSide.load(root, "di", false));
        assertTrue(error.getMessage().contains("constant feature"));
    }
}
