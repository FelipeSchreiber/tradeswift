package com.tradeswift.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.quarkus.test.junit.QuarkusTest;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

    @Test
    void performanceGroupsAndSortsFundAndCdiSeries(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("top_funds_quant.csv"), """
                DT_COMPTC,fund_name,same_base_VL_QUOTA
                2024-01-03,Fund A,1.2
                2024-01-01,Fund B,0.9
                2024-01-02,Fund A,1.1
                """);
        Files.writeString(tempDir.resolve("cdi_data.csv"), """
                data_90200,indice_di_90200
                2024-01-03,101
                2024-01-02,100
                """);
        var result = HedgeFundsResource.performance(tempDir, "top_funds_quant.csv", "Top Quant Funds");
        assertEquals(Map.of("title", "Top Quant Funds Performance", "series", Map.of(
                "Fund A", Map.of("dates", List.of("2024-01-02", "2024-01-03"), "values", List.of(1.1, 1.2)),
                "Fund B", Map.of("dates", List.of("2024-01-01"), "values", List.of(0.9)),
                "CDI", Map.of("dates", List.of("2024-01-02", "2024-01-03"), "values", List.of(100.0, 101.0))
        )), result);
    }

    @Test
    void performanceHandlesMissingFundAndCdiData(@TempDir Path tempDir) throws Exception {
        assertEquals(Map.of("title", "Top Quant Funds", "series", Map.of()),
                HedgeFundsResource.performance(tempDir, "top_funds_quant.csv", "Top Quant Funds"));
        Files.writeString(tempDir.resolve("top_funds_quant.csv"), "DT_COMPTC,fund_name,same_base_VL_QUOTA\n");
        assertEquals(Map.of("title", "Top Quant Funds", "series", Map.of()),
                HedgeFundsResource.performance(tempDir, "top_funds_quant.csv", "Top Quant Funds"));
        Files.writeString(tempDir.resolve("top_funds_quant.csv"),
                "DT_COMPTC,fund_name,same_base_VL_QUOTA\n2024-01-01,A,1\n");
        assertThrows(NoSuchFileException.class,
                () -> HedgeFundsResource.performance(tempDir, "top_funds_quant.csv", "Top Quant Funds"));
    }

    @Test
    void performanceEndpointsSupportMethodsAndRedirects() {
        for (String endpoint : List.of("top-quant-funds", "selected-quant-funds", "all-quant-funds", "industry-funds")) {
            String path = "/api/hedge-funds/" + endpoint;
            given().get(path).then().statusCode(200);
            given().redirects().follow(false).get(path + "/").then().statusCode(307);
            given().post(path).then().statusCode(405);
        }
    }
}
