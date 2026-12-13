package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.quarkus.test.junit.QuarkusTest;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

@QuarkusTest
class HedgeFundsResourceTest {
    @Test
    void seriesSortsAndConvertsToBillions() throws Exception {
        var result = HedgeFundsResource.aumTimeSeries(Path.of("src/test/resources/hedge-funds-aum.csv"));
        assertEquals(Map.of("title", "Quant Sector AUM Over Time", "series", Map.of("AUM", Map.of(
                "dates", List.of("2024-01-02", "2024-01-03", "2024-01-04"),
                "values", List.of(2.0, 1.5, .5)))), result);
    }

    @Test
    void missingAndUnsupportedDataMatchOriginalFallback() throws Exception {
        assertEquals(Map.of("title", "Quant Sector AUM", "series", Map.of()),
                HedgeFundsResource.aumTimeSeries(Path.of("data/processors/funds/index_master_aum_weighted_pct.csv")));
        given().get("/api/hedge-funds/aum-time-series").then().statusCode(200);
        given().redirects().follow(false).get("/api/hedge-funds/aum-time-series/").then().statusCode(307);
        given().post("/api/hedge-funds/aum-time-series").then().statusCode(405);
    }
}
