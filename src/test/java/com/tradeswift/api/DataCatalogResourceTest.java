package com.tradeswift.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataCatalogResourceTest {
    @TempDir Path temporaryDirectory;
    private String previousRoot;
    private String previousBinanceApi;
    private DataCatalogResource resource;
    private ObjectMapper mapper;

    @BeforeEach void setUp() throws Exception {
        previousRoot = System.getProperty("tradeswift.ckan.dir");
        previousBinanceApi = System.getProperty("tradeswift.binance.api");
        System.setProperty("tradeswift.ckan.dir", temporaryDirectory.resolve("ckan").toString());
        mapper = new ObjectMapper();
        resource = new DataCatalogResource();
        resource.mapper = mapper;
        Path dataset = temporaryDirectory.resolve("ckan/acme/sample");
        Files.createDirectories(dataset);
        Files.writeString(temporaryDirectory.resolve("ckan/catalog.json"), """
                {"updated":"2024-01-03T00:00:00+00:00","datasets":[
                  {"id":"acme/sample","name":"sample","title":"Sample","owner_org":"acme",
                   "version":"1.0.0","keywords":["test"],"resources":["bars"]}]}
                """);
        Files.writeString(dataset.resolve("bars.csv"), "date,value\n2024-01-01,1\n2024-01-02,\n2024-01-03,3\n");
        Files.writeString(dataset.resolve("datapackage.json"), """
                {"name":"sample","resources":[{"name":"bars","path":"bars.csv","format":"csv",
                 "bytes":42,"rowcount":3,"schema":{"fields":[{"name":"date"},{"name":"value"}],"primaryKey":["date"]}}]}
                """);
    }

    @AfterEach void restoreRoot() {
        if (previousRoot == null) System.clearProperty("tradeswift.ckan.dir");
        else System.setProperty("tradeswift.ckan.dir", previousRoot);
        if (previousBinanceApi == null) System.clearProperty("tradeswift.binance.api");
        else System.setProperty("tradeswift.binance.api", previousBinanceApi);
    }

    @Test void catalogEnrichesDatasetAndAggregatesResourceStats() throws Exception {
        var response = resource.catalog();
        assertEquals(200, response.getStatus());
        JsonNode body = mapper.valueToTree(response.getEntity());
        assertEquals(1, body.path("stats").path("n_datasets").asInt());
        assertEquals(1, body.path("stats").path("n_resources").asInt());
        assertEquals(42, body.path("stats").path("total_bytes").asInt());
        assertEquals(3, body.path("stats").path("total_rows").asInt());
        assertEquals(2, body.path("datasets").get(0).path("resources").get(0).path("n_fields").asInt());
        assertEquals("date", body.path("datasets").get(0).path("resources").get(0).path("primary_key").get(0).asText());
    }

    @Test void packageAndCsvPreviewPreserveShapeAndNullValues() {
        assertEquals(200, resource.dataset("acme", "sample").getStatus());
        var response = resource.resourcePreview("acme", "sample", "bars", 2);
        assertEquals(200, response.getStatus());
        JsonNode body = mapper.valueToTree(response.getEntity());
        assertEquals(List.of("date", "value"), mapper.convertValue(body.path("columns"), mapper.getTypeFactory().constructCollectionType(List.class, String.class)));
        assertEquals(2, body.path("preview_rows").asInt());
        assertEquals(2, body.path("rows").size());
        assertTrue(body.path("rows").get(1).get(1).isNull());
    }

    @Test void previewsCkanRecordArraysLineRecordsAndLatin1() throws Exception {
        Path dataset = temporaryDirectory.resolve("ckan/acme/sample");
        Files.writeString(dataset.resolve("records.json"), "  \n[{\"x\":1},{\"x\":2}]");
        Files.writeString(dataset.resolve("lines.ndjson"), "{\"x\":1}\n\n{\"x\":2}\n");
        Files.writeString(dataset.resolve("latin.csv"), "name,value\nação,1\nSão Paulo,2\n", StandardCharsets.ISO_8859_1);
        Files.writeString(dataset.resolve("datapackage.json"), """
                {"resources":[
                  {"name":"array","path":"records.json","format":"ndjson","rowcount":2},
                  {"name":"lines","path":"lines.ndjson","format":"ndjson","rowcount":2},
                  {"name":"latin","path":"latin.csv","encoding":"ISO-8859-1","rowcount":2}
                ]}
                """);
        var array = resource.resourcePreview("acme", "sample", "array", 1);
        assertEquals(mapper.readTree("""
                {"columns":["x"],"rows":[[1]],"rowcount":2,"preview_rows":1}
                """), array.getEntity());
        var lines = resource.resourcePreview("acme", "sample", "lines", 2);
        assertEquals(mapper.readTree("[[1],[2]]"), mapper.valueToTree(lines.getEntity()).path("rows"));
        var latin = resource.resourcePreview("acme", "sample", "latin", 2);
        assertEquals("ação", mapper.valueToTree(latin.getEntity()).at("/rows/0/0").asText());
        assertEquals("São Paulo", mapper.valueToTree(latin.getEntity()).at("/rows/1/0").asText());
    }

    @Test void previewReportsMissingPackagesResourcesAndUnsupportedFormats() throws Exception {
        assertEquals(404, resource.dataset("missing", "dataset").getStatus());
        assertEquals(404, resource.resourcePreview("acme", "sample", "missing", 20).getStatus());
        assertEquals(422, resource.resourcePreview("acme", "sample", "bars", 501).getStatus());
        Path packagePath = temporaryDirectory.resolve("ckan/acme/sample/datapackage.json");
        Files.writeString(packagePath, "{\"resources\":[{\"name\":\"bars\",\"path\":\"bars.csv\",\"format\":\"parquet\"}]}");
        assertEquals(500, resource.resourcePreview("acme", "sample", "bars", 20).getStatus());
        Files.writeString(packagePath, "{\"resources\":[{\"name\":\"bars\",\"path\":\"bars.csv\",\"format\":\"unknown\"}]}");
        assertEquals(400, resource.resourcePreview("acme", "sample", "bars", 20).getStatus());
    }

    @Test void binanceIngestPersistsCsvDatapackageAndCatalogFromSpotResponse() throws Exception {
        String payload = "[[1704067200000,\"100.0\",\"110.0\",\"90.0\",\"105.0\",\"5.0\",1704153599999,\"500.0\",10,\"2.0\",\"200.0\",\"0\"],"
                + "[1704153600000,\"105.0\",\"115.0\",\"100.0\",\"110.0\",\"6.0\",1704239999999,\"660.0\",11,\"3.0\",\"330.0\",\"0\"],"
                + "[1704240000000,\"110.0\",\"120.0\",\"105.0\",\"115.0\",\"7.0\",1704326399999,\"805.0\",12,\"4.0\",\"460.0\",\"0\"]]";
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v3/klines", exchange -> {
            byte[] body = payload.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        System.setProperty("tradeswift.binance.api", "http://127.0.0.1:" + server.getAddress().getPort());
        try {
            JsonNode request = mapper.readTree("{\"symbol\":\"BTCUSDT\",\"interval\":\"1d\",\"limit\":2}");
            var response = resource.ingestBinance(request);
            assertEquals(200, response.getStatus());
            JsonNode body = mapper.valueToTree(response.getEntity());
            assertEquals(2, body.path("rows").asInt());
            assertEquals("2024-01-02 00:00:00+00:00", body.path("coverage_start").asText());
            assertEquals("2024-01-03 00:00:00+00:00", body.path("coverage_end").asText());
            JsonNode packageResponse = mapper.readTree(Files.readString(
                    Path.of(body.path("datapackage").asText())));
            assertEquals(2, packageResponse.path("resources").get(0).path("rowcount").asInt());
            JsonNode resourceMetadata = packageResponse.path("resources").get(0);
            String expectedCsv = "symbol,interval,open_time,open,high,low,close,volume,close_time,quote_volume,trades,taker_buy_base,taker_buy_quote\n"
                    + "BTCUSDT,1d,2024-01-02 00:00:00+00:00,105.0,115.0,100.0,110.0,6.0,2024-01-02 23:59:59.999000+00:00,660.0,11,3.0,330.0\n"
                    + "BTCUSDT,1d,2024-01-03 00:00:00+00:00,110.0,120.0,105.0,115.0,7.0,2024-01-03 23:59:59.999000+00:00,805.0,12,4.0,460.0\n";
            Path packageFile = Path.of(body.path("datapackage").asText());
            assertEquals(expectedCsv, Files.readString(packageFile.getParent().resolve(resourceMetadata.path("path").asText())));
            assertEquals("sha256:2438fbf6d2284170b5971d9aba3379b5de8ab111d920baef33f68fa018d2ed3b",
                    resourceMetadata.path("hash").asText());
            assertEquals("datetime", resourceMetadata.path("schema").path("fields").get(2).path("type").asText());
            assertEquals("integer", resourceMetadata.path("schema").path("fields").get(10).path("type").asText());
            assertEquals("2024-01-02", packageResponse.path("extras").path("coverage_start").asText());
            assertEquals("2024-01-03", packageResponse.path("extras").path("coverage_end").asText());
            JsonNode catalog = mapper.valueToTree(resource.catalog().getEntity());
            assertEquals(2, catalog.path("stats").path("n_datasets").asInt());
            var preview = resource.resourcePreview("binance", "binance-btcusdt-1d", "btcusdt-1d", 2);
            assertEquals(2, mapper.valueToTree(preview.getEntity()).path("preview_rows").asInt());
        } finally {
            server.stop(0);
        }
    }

    @Test void binanceIngestRejectsInvalidRequestTypesBeforeFetching() throws Exception {
        assertEquals(422, resource.ingestBinance(mapper.readTree("null")).getStatus());
        assertEquals(422, resource.ingestBinance(mapper.readTree("{\"symbol\":null}")).getStatus());
        assertEquals(422, resource.ingestBinance(mapper.readTree("{\"interval\":2}")).getStatus());
        assertEquals(422, resource.ingestBinance(mapper.readTree("{\"start\":7}")).getStatus());
        assertEquals(422, resource.ingestBinance(mapper.readTree("{\"limit\":2.5}")).getStatus());
    }
}
