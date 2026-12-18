package com.tradeswift.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CkanPipeTest {
    @TempDir Path temp;

    @Test void writesResourceMetadataAndUpsertsDatasetAndCatalog() {
        var pipe = new CkanPipe(temp.resolve("ckan"));
        var dataset = new CkanSchema.Dataset("Prices", "Prices", "Acme");
        var resource = new CkanSchema.Resource("bars", "bars.csv");
        byte[] csv = "a,b\n1,2\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Path descriptor = pipe.ingest(csv, 1, dataset, resource);
        assertEquals(temp.resolve("ckan/acme/prices/datapackage.json"), descriptor);
        assertArrayEquals(csv, pipe.readResource("acme", "prices", "bars"));
        JsonNode packageJson = pipe.loadDatapackage("acme", "prices");
        assertEquals(8, packageJson.path("resources").get(0).path("bytes").asInt());
        assertEquals("sha256:492d5ea496056f1a6a6592241032fab764c321596317930b4fa0e1e8bc3b7470",
                packageJson.path("resources").get(0).path("hash").asText());
        assertEquals(1, packageJson.path("resources").get(0).path("rowcount").asInt());
        pipe.ingest(csv, 1, dataset, resource);
        assertEquals(1, pipe.loadDatapackage("acme", "prices").path("resources").size());
        assertEquals(1, pipe.loadCatalog().path("datasets").size());
    }

    @Test void missingResourceFailsClearly() {
        var pipe = new CkanPipe(temp.resolve("ckan"));
        var dataset = new CkanSchema.Dataset("Prices", "Prices", "Acme");
        pipe.ingest(new byte[0], 0, dataset, new CkanSchema.Resource("bars", "bars.csv"));
        try { pipe.readResource("acme", dataset.name, "missing"); throw new AssertionError("expected missing resource"); }
        catch (IllegalArgumentException ex) { assertEquals("Recurso 'missing' não existe em acme/prices", ex.getMessage()); }
    }

    @Test void serializesTypedRowsToThePandasCsvFixture() throws Exception {
        var pipe = new CkanPipe(temp.resolve("ckan"));
        var dataset = new CkanSchema.Dataset("Prices", "Prices", "Acme");
        var resource = new CkanSchema.Resource("bars", "bars.csv");
        List<List<?>> rows = List.of(
                Arrays.asList("alpha", 1.0, true, null),
                Arrays.asList("item,2", 1.25, false, null),
                Arrays.asList("say \"hi\"", 2.0, true, null));
        pipe.ingestCsv(List.of("name", "value", "flag", "missing"), rows, dataset, resource);
        assertArrayEquals(Files.readAllBytes(Path.of("tests/fixtures/ckan-csv/reference.csv")),
                pipe.readResource("acme", "prices", "bars"));
        var csvRecords = pipe.readResourceRecords("acme", "prices", "bars");
        assertEquals(3, csvRecords.size());
        assertEquals("alpha", csvRecords.get(0).path("name").asText());
        assertEquals(1.0, csvRecords.get(0).path("value").asDouble());
        assertEquals(true, csvRecords.get(0).path("flag").asBoolean());
        assertEquals(true, csvRecords.get(0).path("missing").isNull());
        assertEquals(3, pipe.loadDatapackage("acme", "prices").path("resources").get(0).path("rowcount").asInt());
        byte[] json = Files.readAllBytes(Path.of("tests/fixtures/ckan-csv/reference.json"));
        var jsonResource = new CkanSchema.Resource("bars-json", "bars.json"); jsonResource.format = "json";
        pipe.ingestRecords(List.of("name", "value", "flag", "missing"), rows, dataset, jsonResource);
        assertArrayEquals(json, pipe.readResource("acme", "prices", "bars-json"));
        assertEquals(1.0, pipe.readResourceRecords("acme", "prices", "bars-json").get(0).path("value").asDouble());
        var ndjsonResource = new CkanSchema.Resource("bars-ndjson", "bars.ndjson"); ndjsonResource.format = "ndjson";
        pipe.ingestRecords(List.of("name", "value", "flag", "missing"), rows, dataset, ndjsonResource);
        assertArrayEquals(json, pipe.readResource("acme", "prices", "bars-ndjson"));
        var latin1Resource = new CkanSchema.Resource("latin1", "latin1.csv"); latin1Resource.encoding = "ISO-8859-1";
        pipe.ingestCsv(List.of("name", "value"), List.of(List.of("ação", 1), List.of("São Paulo", 2)), dataset, latin1Resource);
        assertArrayEquals(Files.readAllBytes(Path.of("tests/fixtures/ckan-csv/latin1-reference.csv")),
                pipe.readResource("acme", "prices", "latin1"));
        var decoded = pipe.readResourceRecords("acme", "prices", "latin1");
        assertEquals("ação", decoded.at("/0/name").asText());
        assertEquals("São Paulo", decoded.at("/1/name").asText());
        var unicodeJson = new CkanSchema.Resource("unicode-json", "unicode.json"); unicodeJson.format = "json";
        pipe.ingestRecords(List.of("name", "value"), List.of(List.of("ação", 1.0), List.of("São Paulo", 2.0), List.of("🌊", 3.0)), dataset, unicodeJson);
        assertArrayEquals(Files.readAllBytes(Path.of("tests/fixtures/ckan-csv/unicode-reference.json")),
                pipe.readResource("acme", "prices", "unicode-json"));
        var precisionJson = new CkanSchema.Resource("precision-json", "precision.json"); precisionJson.format = "json";
        pipe.ingestRecords(List.of("value"), List.of(List.of(1.123456789012), List.of(1.23456789125), List.of(1.2345e-11)), dataset, precisionJson);
        assertArrayEquals(Files.readAllBytes(Path.of("tests/fixtures/ckan-csv/precision-reference.json")),
                pipe.readResource("acme", "prices", "precision-json"));
    }

    @Test void parquetResourcesRoundTripAndReadPandasFiles() throws Exception {
        var pipe = new CkanPipe(temp);
        var dataset = new CkanSchema.Dataset("Prices", "Prices", "Acme");
        var resource = new CkanSchema.Resource("quotes", "quotes.parquet");
        resource.format = "parquet";
        var columns = List.of("quote\"name", "number", "active", "missing");
        List<List<?>> rows = List.of(Arrays.asList("a'b", 7, true, null), Arrays.asList("🌊", 1.25, false, null));
        pipe.ingestRecords(columns, rows, dataset, resource);
        byte[] bytes = pipe.readResource("acme", "prices", "quotes");
        assertEquals("PAR1", new String(bytes, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals((long) bytes.length, resource.bytes);
        assertEquals(2L, resource.rowcount);
        assertEquals("sha256:" + java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes)), resource.hash);
        var records = pipe.readResourceRecords("acme", "prices", "quotes");
        assertEquals("a'b", records.get(0).path("quote\"name").asText());
        assertEquals("🌊", records.get(1).path("quote\"name").asText());
        assertEquals(1.25, records.get(1).path("number").asDouble());
        assertEquals(true, records.get(0).path("active").booleanValue());
        assertEquals(true, records.get(0).path("missing").isNull());
        pipe.ingestRecords(columns, List.of(), dataset, resource);
        assertEquals(0, pipe.readResourceRecords("acme", "prices", "quotes").size());
        var preview = Parquet.read(Path.of("tests/stack/ckan/bars.parquet"), 2);
        assertEquals(List.of("fund","number","value","active","missing"), preview.columns());
        assertEquals(List.of(Arrays.asList("São Paulo",7L,.375,true,null),
                Arrays.asList("🌊",8L,null,false,null)), preview.rows());
    }
}
