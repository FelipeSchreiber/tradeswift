package com.tradeswift.forecast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ForecastAnomaliesTest {
    @TempDir Path temp;

    @Test void comparesDirectionsAndWritesAssetAndCombinedFlags() throws Exception {
        Path forecasts = Files.createDirectories(temp.resolve("forecasts"));
        Path prices = Files.createDirectories(temp.resolve("prices"));
        for (String asset : new String[]{"di", "ibov", "usdbrl"}) {
            Files.writeString(forecasts.resolve("market_forecast_" + asset + ".csv"), "date,predicted\n2025-01-01,1\n2025-01-02,1\n");
            Files.writeString(prices.resolve("returns_data_" + asset + ".csv"), "date,return\n2025-01-01,0.03\n2025-01-02,-0.02\n");
        }
        var rows = ForecastAnomalies.run(forecasts, prices);
        assertEquals(2, rows.size());
        assertEquals(3, rows.getFirst().total());
        assertEquals(0, rows.get(1).total());
        assertEquals("date,anomaly_di,anomaly_ibov,anomaly_usdbrl,total_anomalies", Files.readString(prices.resolve("combined_anomalies.csv")).lines().findFirst().orElseThrow());
    }
}
