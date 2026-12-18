package com.tradeswift.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CkanSchemaTest {
    @Test void serializesDatasetAndResourceLikePythonReference() throws Exception {
        var resource = new CkanSchema.Resource("prices", "prices.csv");
        resource.fields = List.of(new CkanSchema.Field("date", "datetime", "UTC session date", null),
                new CkanSchema.Field("close", "number", "", null));
        resource.primaryKey = List.of("date"); resource.bytes = 19L; resource.hash = "sha256:abc"; resource.rowcount = 2L;
        resource.created = "2024-01-01T00:00:00+00:00"; resource.lastModified = "2024-01-02T00:00:00+00:00";
        var dataset = new CkanSchema.Dataset("ACME Prices", "Daily prices", "ACME Markets");
        dataset.description = "Fixture"; dataset.keywords = List.of("prices", "daily");
        dataset.created = resource.created; dataset.lastModified = resource.lastModified; dataset.resources.add(resource);
        var mapper = new ObjectMapper();
        var actual = dataset.toDatapackage();
        var expected = mapper.readTree(Path.of("src/test/resources/ckan-schema-reference.json").toFile());
        assertEquals(expected.toString(), actual.toString());
    }

    @Test void mapsPandasDtypesAndSlugRules() {
        assertEquals("acme-markets", CkanSchema.slugify("ACME Markets"));
        assertEquals("dataset", CkanSchema.slugify(" !!! "));
        assertEquals("integer", CkanSchema.frictionlessType("Int64"));
        assertEquals("boolean", CkanSchema.frictionlessType("bool"));
        assertEquals("duration", CkanSchema.frictionlessType("timedelta64[ns]"));
        assertEquals("datetime", CkanSchema.frictionlessType("datetime64[ns, UTC]"));
        assertEquals("string", CkanSchema.frictionlessType("object"));
        assertEquals(true, CkanSchema.utcNowIso().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\+00:00"));
        assertEquals(List.of("a"), CkanSchema.fieldsFromDtypes(Map.of("a", "int64"), Map.of()).stream().map(CkanSchema.Field::name).toList());
    }
}
