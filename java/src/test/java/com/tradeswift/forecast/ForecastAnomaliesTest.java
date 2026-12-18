package com.tradeswift.forecast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import com.tradeswift.forecast.ForecastAnomalies.Observation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ForecastAnomaliesTest {
    @TempDir Path temp;

    @Test void matchesSklearnThresholdGroupingAndTrapezoidalArea() {
        var curve = ForecastAnomalies.rocCurve(List.of(new Observation(.1,false),new Observation(.4,false),
                new Observation(.35,true),new Observation(.8,true),new Observation(.4,false),
                new Observation(.95,true),new Observation(.75,true),new Observation(.9,true)));
        assertEquals(List.of(0.,0.,0.,2./3,2./3,1.),curve.falsePositiveRate());
        assertEquals(List.of(0.,.2,.8,.8,1.,1.),curve.truePositiveRate());
        assertEquals(.8666666666666667,curve.area(),1e-14);
        assertEquals(null, ForecastAnomalies.rocCurve(List.of(new Observation(.9,true))).area());
    }

    @Test void comparesDirectionsAndWritesAssetAndCombinedFlags() throws Exception {
        Path forecasts = Files.createDirectories(temp.resolve("forecasts"));
        Path prices = Files.createDirectories(temp.resolve("prices"));
        for (String asset : new String[]{"di", "ibov", "usdbrl"}) {
            Files.writeString(forecasts.resolve("market_forecast_" + asset + ".csv"), "date,signal\n2025-01-01,1\n2025-01-02,1\n");
            Files.writeString(prices.resolve("returns_data_" + asset + ".csv"), "date,return\n2025-01-01,0.03\n2025-01-02,-0.02\n");
        }
        var rows = ForecastAnomalies.run(forecasts, prices);
        assertEquals(2, rows.size());
        assertEquals(true, Files.exists(prices.resolve("roc_di.plotly.json")));
        assertEquals(3, rows.getFirst().total());
        assertEquals(0, rows.get(1).total());
        assertEquals(",date,anomaly_di", Files.readString(prices.resolve("anomaly_di.csv")).lines().findFirst().orElseThrow());
        assertEquals("date,anomaly_di,anomaly_ibov,anomaly_usdbrl,total_anomalies", Files.readString(prices.resolve("combined_anomalies.csv")).lines().findFirst().orElseThrow());
    }

    @Test void expandsDuplicateDateJoinsAndSortsTheCombinedOuterJoin() throws Exception {
        Path forecasts = Files.createDirectories(temp.resolve("duplicate-forecasts"));
        Path prices = Files.createDirectories(temp.resolve("duplicate-prices"));
        for (String asset : new String[]{"di", "ibov", "usdbrl"}) {
            String forecastRows = asset.equals("di")
                    ? "2025-01-02,1\n2025-01-01,1\n2025-01-01,0\n"
                    : "2025-01-02,1\n2025-01-01,1\n";
            String returnRows = asset.equals("di")
                    ? "2025-01-02,0.03\n2025-01-01,0.03\n2025-01-01,-0.03\n"
                    : "2025-01-02,0.03\n2025-01-01,0.03\n";
            Files.writeString(forecasts.resolve("market_forecast_" + asset + ".csv"), "date,predicted\n" + forecastRows);
            Files.writeString(prices.resolve("returns_data_" + asset + ".csv"), "date,return\n" + returnRows);
        }
        var rows = ForecastAnomalies.run(forecasts, prices);
        assertEquals(5, rows.size());
        assertEquals("2025-01-01", rows.getFirst().date());
        assertEquals("2025-01-02", rows.getLast().date());
        assertEquals(",date,anomaly_di\n0,2025-01-02,1\n1,2025-01-01,1\n2,2025-01-01,0\n3,2025-01-01,0\n4,2025-01-01,1\n",
                Files.readString(prices.resolve("anomaly_di.csv")).replace("\r\n", "\n"));
    }
}
