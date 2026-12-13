package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

@Path("/api/data")
@Produces(MediaType.APPLICATION_JSON)
public class DataCatalogResource {
    @Inject ObjectMapper mapper;

    @GET
    @Path("/catalog")
    public Response catalog() {
        try {
            java.nio.file.Path catalogPath = ckanRoot().resolve("catalog.json");
            JsonNode catalog;
            if (Files.exists(catalogPath)) {
                catalog = readJson(catalogPath);
            } else {
                ObjectNode emptyCatalog = mapper.createObjectNode();
                emptyCatalog.putNull("updated");
                emptyCatalog.set("datasets", mapper.createArrayNode());
                catalog = emptyCatalog;
            }
            ArrayNode datasets = mapper.createArrayNode();
            JsonNode sourceDatasets = catalog.path("datasets");
            if (sourceDatasets.isArray()) {
                for (JsonNode dataset : sourceDatasets) {
                    datasets.add(enrichDataset(dataset));
                }
            }
            Map<String, Integer> byOrg = new LinkedHashMap<>();
            int resources = 0;
            long bytes = 0;
            long rows = 0;
            for (JsonNode dataset : datasets) {
                byOrg.merge(dataset.path("owner_org").asText("—"), 1, Integer::sum);
                for (JsonNode resource : dataset.path("resources")) {
                    resources++;
                    bytes += resource.path("bytes").asLong(0);
                    rows += resource.path("rowcount").asLong(0);
                }
            }
            ObjectNode stats = mapper.createObjectNode()
                    .put("n_datasets", datasets.size())
                    .put("n_resources", resources)
                    .put("n_orgs", byOrg.size())
                    .put("total_bytes", bytes)
                    .put("total_rows", rows);
            stats.set("by_org", mapper.valueToTree(byOrg));
            ObjectNode result = mapper.createObjectNode();
            result.set("updated", catalog.path("updated").isMissingNode()
                    ? mapper.getNodeFactory().nullNode() : catalog.path("updated"));
            result.set("stats", stats);
            result.set("datasets", datasets);
            return Response.ok(result).build();
        } catch (IOException ex) {
            return error(500, "Falha ao ler catálogo: " + ex.getMessage());
        }
    }

    @GET
    @Path("/dataset/{ownerOrg}/{name}")
    public Response dataset(@PathParam("ownerOrg") String ownerOrg,
                            @PathParam("name") String name) {
        java.nio.file.Path path = datasetDir(ownerOrg, name).resolve("datapackage.json");
        try {
            return Response.ok(readJson(path)).build();
        } catch (IOException ex) {
            if (!Files.exists(path)) return error(404, "datapackage.json não encontrado: " + path);
            return error(500, "Falha ao ler datapackage.json: " + ex.getMessage());
        }
    }

    @GET
    @Path("/dataset/{ownerOrg}/{name}/resource/{resource}/preview")
    public Response resourcePreview(@PathParam("ownerOrg") String ownerOrg,
                                    @PathParam("name") String name,
                                    @PathParam("resource") String resourceName,
                                    @QueryParam("limit") Integer requestedLimit) {
        int limit = requestedLimit == null ? 20 : requestedLimit;
        if (limit < 1 || limit > 500) return error(422, "limit must be between 1 and 500");
        java.nio.file.Path packagePath = datasetDir(ownerOrg, name).resolve("datapackage.json");
        final JsonNode datapackage;
        try {
            datapackage = readJson(packagePath);
        } catch (IOException ex) {
            return Files.exists(packagePath) ? error(500, ex.getMessage())
                    : error(404, "datapackage.json não encontrado: " + packagePath);
        }
        JsonNode resource = null;
        for (JsonNode candidate : datapackage.path("resources")) {
            if (candidate.path("name").asText().equals(resourceName)) {
                resource = candidate;
                break;
            }
        }
        if (resource == null) return error(404, "Recurso '" + resourceName + "' não existe.");
        String relative = resource.path("path").asText("");
        java.nio.file.Path file = datasetDir(ownerOrg, name).resolve(relative);
        if (!Files.exists(file)) return error(404, "Arquivo não encontrado: " + file);
        String format = resource.path("format").asText("csv");
        try {
            TablePreview preview = switch (format) {
                case "csv" -> readCsv(file, limit);
                case "json" -> readJsonTable(file, limit);
                case "ndjson" -> readNdjson(file, limit);
                default -> throw new UnsupportedFormat(format);
            };
            ObjectNode result = mapper.createObjectNode();
            result.set("columns", mapper.valueToTree(preview.columns()));
            result.set("rows", mapper.valueToTree(preview.rows()));
            result.set("rowcount", resource.path("rowcount").isMissingNode()
                    ? mapper.getNodeFactory().nullNode() : resource.path("rowcount"));
            result.put("preview_rows", preview.rows().size());
            return Response.ok(result).build();
        } catch (UnsupportedFormat ex) {
            return error(400, "Formato não suportado: " + ex.format);
        } catch (Exception ex) {
            return error(500, "Falha ao ler recurso: " + ex.getMessage());
        }
    }

    @POST
    @Path("/ingest/binance")
    public Response ingestBinance() {
        return error(501, "Binance ingestion is not ported yet");
    }

    private ObjectNode enrichDataset(JsonNode dataset) throws IOException {
        String org = dataset.path("owner_org").asText("—");
        String name = dataset.path("name").asText();
        List<JsonNode> resources = new ArrayList<>();
        try {
            JsonNode datapackage = readJson(datasetDir(org, name).resolve("datapackage.json"));
            for (JsonNode resource : datapackage.path("resources")) resources.add(resourceSummary(resource));
        } catch (IOException ex) {
            if (Files.exists(datasetDir(org, name).resolve("datapackage.json"))) throw ex;
            for (JsonNode resource : dataset.path("resources")) {
                ObjectNode summary = mapper.createObjectNode();
                summary.set("name", resource);
                resources.add(summary);
            }
        }
        long bytes = 0;
        long rows = 0;
        for (JsonNode resource : resources) {
            bytes += resource.path("bytes").asLong(0);
            rows += resource.path("rowcount").asLong(0);
        }
        ObjectNode result = mapper.createObjectNode();
        copyIfPresent(dataset, result, "id", "name", "title", "version", "keywords", "last_modified");
        result.put("owner_org", org).put("bytes", bytes).put("rowcount", rows);
        result.set("resources", mapper.valueToTree(resources));
        return result;
    }

    private ObjectNode resourceSummary(JsonNode resource) {
        ObjectNode result = mapper.createObjectNode();
        copyIfPresent(resource, result, "name", "path", "format", "bytes", "rowcount", "hash", "last_modified");
        JsonNode fields = resource.path("schema").path("fields");
        result.put("n_fields", fields.isArray() ? fields.size() : 0);
        JsonNode primaryKey = resource.path("schema").path("primaryKey");
        result.set("primary_key", primaryKey.isMissingNode() ? mapper.createArrayNode() : primaryKey);
        return result;
    }

    private static void copyIfPresent(JsonNode source, ObjectNode target, String... fields) {
        for (String field : fields) if (source.has(field)) target.set(field, source.get(field));
    }

    private TablePreview readCsv(java.nio.file.Path path, int limit) throws IOException {
        CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
        try (CSVParser parser = CSVParser.parse(path, StandardCharsets.UTF_8, format)) {
            List<String> columns = parser.getHeaderNames();
            List<List<Object>> rows = new ArrayList<>();
            for (CSVRecord record : parser) {
                if (rows.size() == limit) break;
                List<Object> row = new ArrayList<>();
                for (String column : columns) row.add(inferCsvValue(record.get(column)));
                rows.add(row);
            }
            return new TablePreview(columns, rows);
        }
    }

    private static Object inferCsvValue(String value) {
        if (value.isEmpty() || value.equalsIgnoreCase("nan") || value.equalsIgnoreCase("null")) return null;
        if (value.equalsIgnoreCase("true")) return true;
        if (value.equalsIgnoreCase("false")) return false;
        try {
            if (value.matches("[+-]?\\d+")) return Long.parseLong(value);
            double number = Double.parseDouble(value);
            if (Double.isFinite(number)) return number;
        } catch (NumberFormatException ignored) {
            // Keep values that cannot be represented as a JSON number as strings.
        }
        return value;
    }

    private TablePreview readJsonTable(java.nio.file.Path path, int limit) throws IOException {
        JsonNode data = readJson(path);
        List<String> columns = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        if (data.isArray()) {
            if (data.isEmpty()) return new TablePreview(columns, rows);
            JsonNode first = data.get(0);
            if (first.isObject()) {
                first.fieldNames().forEachRemaining(columns::add);
                for (JsonNode item : data) {
                    if (rows.size() == limit) break;
                    List<Object> row = new ArrayList<>();
                    for (String column : columns) row.add(toJavaValue(item.get(column)));
                    rows.add(row);
                }
            }
        } else if (data.isObject()) {
            data.fieldNames().forEachRemaining(columns::add);
            int n = columns.stream().map(data::path).filter(JsonNode::isArray).mapToInt(JsonNode::size).max().orElse(0);
            for (int i = 0; i < Math.min(limit, n); i++) {
                List<Object> row = new ArrayList<>();
                for (String column : columns) {
                    JsonNode values = data.path(column);
                    row.add(values.isArray() && i < values.size() ? toJavaValue(values.get(i)) : null);
                }
                rows.add(row);
            }
        }
        return new TablePreview(columns, rows);
    }

    private TablePreview readNdjson(java.nio.file.Path path, int limit) throws IOException {
        List<JsonNode> items = new ArrayList<>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) items.add(mapper.readTree(line));
            if (items.size() == limit) break;
        }
        List<String> columns = new ArrayList<>();
        if (!items.isEmpty() && items.get(0).isObject()) items.get(0).fieldNames().forEachRemaining(columns::add);
        List<List<Object>> rows = new ArrayList<>();
        for (JsonNode item : items) {
            List<Object> row = new ArrayList<>();
            for (String column : columns) row.add(toJavaValue(item.get(column)));
            rows.add(row);
        }
        return new TablePreview(columns, rows);
    }

    private static Object toJavaValue(JsonNode value) {
        if (value == null || value.isNull()) return null;
        if (value.isNumber()) return value.numberValue();
        if (value.isBoolean()) return value.booleanValue();
        if (value.isTextual()) return value.textValue();
        return value;
    }

    private JsonNode readJson(java.nio.file.Path path) throws IOException {
        return mapper.readTree(Files.readString(path, StandardCharsets.UTF_8));
    }

    private java.nio.file.Path ckanRoot() {
        String configured = System.getenv("TRADESWIFT_CKAN_DIR");
        if (configured == null || configured.isBlank()) configured = System.getProperty("tradeswift.ckan.dir", "data_lake/ckan");
        return java.nio.file.Path.of(configured).toAbsolutePath().normalize();
    }

    private java.nio.file.Path datasetDir(String ownerOrg, String name) {
        return ckanRoot().resolve(ownerOrg).resolve(name);
    }

    private static Response error(int status, String detail) {
        return Response.status(status).entity(Map.of("detail", detail)).build();
    }

    private record TablePreview(List<String> columns, List<List<Object>> rows) {}
    private static final class UnsupportedFormat extends Exception {
        final String format;
        UnsupportedFormat(String format) { this.format = format; }
    }
}
