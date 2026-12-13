package com.tradeswift.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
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
}
