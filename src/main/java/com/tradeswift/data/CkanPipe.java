package com.tradeswift.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/** CKAN datapackage/catalog persistence for caller-serialized resource bytes. */
public final class CkanPipe {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Path root;

    public CkanPipe() { this(Path.of(System.getProperty("tradeswift.ckan.dir", "data_lake/ckan"))); }
    public CkanPipe(Path root) {
        this.root = root;
        try { Files.createDirectories(root); }
        catch (IOException ex) { throw new IllegalStateException("Cannot create CKAN root: " + root, ex); }
    }

    public Path root() { return root; }
    public Path datasetDir(String ownerOrg, String name) { return root.resolve(ownerOrg).resolve(name); }

    public Path ingest(byte[] resourceBytes, long rowCount, CkanSchema.Dataset dataset, CkanSchema.Resource resource) {
        try {
            Path directory = datasetDir(dataset.ownerOrg, dataset.name);
            Files.createDirectories(directory);
            Path dataPath = directory.resolve(resource.path);
            if (dataPath.getParent() != null) Files.createDirectories(dataPath.getParent());
            Files.write(dataPath, resourceBytes);
            resource.bytes = (long) resourceBytes.length;
            resource.hash = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(resourceBytes));
            resource.rowcount = rowCount;
            resource.lastModified = CkanSchema.utcNowIso();
            dataset.lastModified = CkanSchema.utcNowIso();
            dataset.resources.removeIf(existing -> existing.name.equals(resource.name));
            dataset.resources.add(resource);
            Path datapackage = directory.resolve("datapackage.json");
            writeJson(datapackage, dataset.toDatapackage());
            register(dataset, directory);
            return datapackage;
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("CKAN resource ingestion failed", ex);
        }
    }

    /** Serialize scalar table rows as a pandas-compatible, index-free CSV resource. */
    public Path ingestCsv(List<String> columns, List<? extends List<?>> rows,
                          CkanSchema.Dataset dataset, CkanSchema.Resource resource) {
        Objects.requireNonNull(columns, "columns");
        Objects.requireNonNull(rows, "rows");
        if (!"csv".equalsIgnoreCase(resource.format)) throw new IllegalArgumentException("ingestCsv requires a csv resource format");
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            try (var writer = new java.io.OutputStreamWriter(bytes, java.nio.charset.Charset.forName(resource.encoding));
                 var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
                printer.printRecord(columns);
                for (List<?> row : rows) {
                    if (row.size() != columns.size()) throw new IllegalArgumentException("CSV row width does not match columns");
                    List<String> cells = new ArrayList<>(row.size());
                    for (Object cell : row) cells.add(csvCell(cell));
                    printer.printRecord(cells);
                }
            }
            return ingest(bytes.toByteArray(), rows.size(), dataset, resource);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot serialize CKAN CSV resource", ex);
        }
    }

    /** Serialize ordered scalar rows using the formats accepted by the Python CKAN pipe. */
    public Path ingestRecords(List<String> columns, List<? extends List<?>> rows,
                              CkanSchema.Dataset dataset, CkanSchema.Resource resource) {
        Objects.requireNonNull(columns, "columns"); Objects.requireNonNull(rows, "rows");
        if ("csv".equalsIgnoreCase(resource.format)) return ingestCsv(columns, rows, dataset, resource);
        if (!List.of("json", "ndjson").contains(resource.format.toLowerCase()))
            throw new IllegalArgumentException("Unsupported tabular resource format: " + resource.format);
        try {
            ArrayNode records = JSON.createArrayNode();
            for (List<?> row : rows) {
                if (row.size() != columns.size()) throw new IllegalArgumentException("JSON row width does not match columns");
                ObjectNode record = JSON.createObjectNode();
                for (int i = 0; i < columns.size(); i++) record.set(columns.get(i), jsonCell(row.get(i)));
                records.add(record);
            }
            byte[] bytes = JSON.writer().with(JsonGenerator.Feature.ESCAPE_NON_ASCII).writeValueAsBytes(records);
            return ingest(bytes, rows.size(), dataset, resource);
        } catch (IOException ex) { throw new IllegalStateException("Cannot serialize CKAN JSON resource", ex); }
    }

    private static JsonNode jsonCell(Object value) {
        if (value == null) return JSON.getNodeFactory().nullNode();
        if (value instanceof JsonNode node) return node;
        return JSON.valueToTree(value);
    }

    private static String csvCell(Object value) {
        if (value == null) return "";
        if (value instanceof Boolean bool) return bool ? "True" : "False";
        if (value instanceof JsonNode node) {
            if (node.isNull() || node.isMissingNode()) return "";
            if (node.isBoolean()) return node.asBoolean() ? "True" : "False";
            return node.isTextual() ? node.asText() : node.asText();
        }
        return value.toString();
    }

    public JsonNode loadDatapackage(String ownerOrg, String datasetName) {
        Path path = datasetDir(ownerOrg, datasetName).resolve("datapackage.json");
        if (!Files.exists(path)) throw new IllegalStateException("datapackage.json não encontrado: " + path);
        try { return JSON.readTree(path.toFile()); }
        catch (IOException ex) { throw new IllegalStateException("Cannot read datapackage: " + path, ex); }
    }

    public byte[] readResource(String ownerOrg, String datasetName, String resourceName) {
        JsonNode datapackage = loadDatapackage(ownerOrg, datasetName);
        JsonNode found = null;
        for (JsonNode candidate : datapackage.path("resources")) {
            if (candidate.path("name").asText().equals(resourceName)) { found = candidate; break; }
        }
        if (found == null) throw new IllegalArgumentException("Recurso '" + resourceName + "' não existe em " + ownerOrg + "/" + datasetName);
        Path path = datasetDir(ownerOrg, datasetName).resolve(found.path("path").asText());
        try { return Files.readAllBytes(path); }
        catch (IOException ex) { throw new IllegalStateException("Cannot read CKAN resource: " + path, ex); }
    }

    public JsonNode loadCatalog() {
        Path path = root.resolve("catalog.json");
        if (!Files.exists(path)) return JSON.createObjectNode().putNull("updated").set("datasets", JSON.createArrayNode());
        try { return JSON.readTree(path.toFile()); }
        catch (IOException ex) { throw new IllegalStateException("Cannot read CKAN catalog: " + path, ex); }
    }

    private void register(CkanSchema.Dataset dataset, Path directory) throws IOException {
        JsonNode previous = loadCatalog();
        String id = dataset.ownerOrg + "/" + dataset.name;
        ObjectNode entry = JSON.createObjectNode().put("id", id).put("name", dataset.name).put("title", dataset.title)
                .put("owner_org", dataset.ownerOrg).put("version", dataset.version);
        entry.set("keywords", JSON.valueToTree(dataset.keywords));
        entry.put("path", root.relativize(directory).toString().replace('\\', '/'));
        ArrayNode resourceNames = entry.putArray("resources"); dataset.resources.forEach(r -> resourceNames.add(r.name));
        entry.put("last_modified", dataset.lastModified);
        List<JsonNode> entries = new ArrayList<>();
        JsonNode existing = previous.path("datasets");
        if (existing.isArray()) existing.forEach(item -> { if (!item.path("id").asText().equals(id)) entries.add(item); });
        entries.add(entry); entries.sort(Comparator.comparing(item -> item.path("id").asText()));
        ArrayNode sorted = JSON.createArrayNode(); entries.forEach(sorted::add);
        ObjectNode catalog = JSON.createObjectNode().put("updated", CkanSchema.utcNowIso()).set("datasets", sorted);
        writeJson(root.resolve("catalog.json"), catalog);
    }

    private static void writeJson(Path path, JsonNode value) throws IOException {
        Files.writeString(path, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value), StandardCharsets.UTF_8);
    }
}
