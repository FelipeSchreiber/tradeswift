package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tradeswift.market.BinanceKlinesCollector;
import com.tradeswift.market.BinanceKlinesCollector.Kline;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.Comparator;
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
    private static final List<String> CANDLE_COLUMNS = List.of("symbol", "interval", "open_time", "open", "high",
            "low", "close", "volume", "close_time", "quote_volume", "trades", "taker_buy_base", "taker_buy_quote");
    private static final Map<String, String> FIELD_DOCS = Map.ofEntries(
            Map.entry("symbol", "Par negociado (ex.: BTCUSDT)."), Map.entry("interval", "Intervalo do candle."),
            Map.entry("open_time", "Início do candle (UTC)."), Map.entry("open", "Preço de abertura."),
            Map.entry("high", "Máxima do período."), Map.entry("low", "Mínima do período."),
            Map.entry("close", "Preço de fechamento."), Map.entry("volume", "Volume na moeda base."),
            Map.entry("close_time", "Fim do candle (UTC)."), Map.entry("quote_volume", "Volume na moeda de cotação."),
            Map.entry("trades", "Número de negócios no período."),
            Map.entry("taker_buy_base", "Volume comprador (base)."),
            Map.entry("taker_buy_quote", "Volume comprador (cotação)."));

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
                case "csv" -> readCsv(file, limit, Charset.forName(resource.path("encoding").asText("utf-8")));
                case "parquet" -> {
                    var table = com.tradeswift.data.Parquet.read(file, limit);
                    yield new TablePreview(table.columns(), table.rows());
                }
                case "json", "ndjson" -> readJsonTable(file, limit, format.equals("ndjson"));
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
    @Consumes(MediaType.APPLICATION_JSON)
    public Response ingestBinance(JsonNode request) {
        if (request == null || !request.isObject()) return error(422, "request must be an object");
        for (String field : List.of("symbol", "interval")) {
            JsonNode value = request.get(field);
            if (value != null && !value.isTextual()) return error(422, field + " must be a string");
        }
        for (String field : List.of("start", "end")) {
            JsonNode value = request.get(field);
            if (value != null && !value.isNull() && !value.isTextual())
                return error(422, field + " must be a string or null");
        }
        String symbol = request.path("symbol").asText("BTCUSDT");
        String interval = request.path("interval").asText("1d");
        String start = optionalText(request, "start");
        String end = optionalText(request, "end");
        JsonNode limitNode = request.get("limit");
        Integer requestedLimit;
        if (limitNode == null) requestedLimit = 1000;
        else if (limitNode.isNull()) requestedLimit = null;
        else if (limitNode.isNumber() && limitNode.asDouble() == limitNode.asInt()) requestedLimit = limitNode.asInt();
        else if (limitNode.isTextual()) requestedLimit = parseLimit(limitNode.asText());
        else if (limitNode.isBoolean()) requestedLimit = limitNode.asBoolean() ? 1 : 0;
        else requestedLimit = null;
        try {
            if (limitNode != null && !limitNode.isNull() && requestedLimit == null)
                return error(422, "limit must be an integer");
            Integer limit = start == null ? requestedLimit : null;
            List<Kline> candles = BinanceKlinesCollector.fetchKlines(symbol, interval, start, end, limit);
            if (candles.isEmpty()) throw new IOException("Nenhum candle retornado para " + symbol + " " + interval + ".");
            java.nio.file.Path packagePath = writeBinancePackage(symbol, interval, candles);
            ObjectNode result = mapper.createObjectNode().put("ok", true)
                    .put("dataset_id", "binance/binance-" + symbol.toLowerCase() + "-" + interval.toLowerCase())
                    .put("rows", candles.size())
                    .put("coverage_start", csvTime(candles.get(0).openTime()))
                    .put("coverage_end", csvTime(candles.get(candles.size() - 1).openTime()))
                    .put("datapackage", packagePath.toString());
            return Response.ok(result).build();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return error(502, "Falha na ingestão: request interrupted");
        } catch (Exception ex) {
            return error(502, "Falha na ingestão: " + ex.getMessage());
        }
    }

    private static Integer parseLimit(String value) {
        try { return Integer.valueOf(value); } catch (NumberFormatException ex) { return null; }
    }

    private java.nio.file.Path writeBinancePackage(String symbol, String interval, List<Kline> candles) throws Exception {
        String sym = symbol.toLowerCase();
        String ival = interval.toLowerCase();
        String datasetName = "binance-" + sym + "-" + ival;
        String resourceName = sym + "-" + ival;
        java.nio.file.Path directory = datasetDir("binance", datasetName);
        Files.createDirectories(directory);
        StringBuilder csv = new StringBuilder(String.join(",", CANDLE_COLUMNS)).append('\n');
        for (Kline candle : candles) {
            List<String> cells = List.of(symbol, interval, csvTime(candle.openTime()), Double.toString(candle.open()), Double.toString(candle.high()),
                    Double.toString(candle.low()), Double.toString(candle.close()), Double.toString(candle.volume()), csvTime(candle.closeTime()), Double.toString(candle.quoteVolume()),
                    Long.toString(candle.trades()), Double.toString(candle.takerBuyBase()), Double.toString(candle.takerBuyQuote()));
            for (int i = 0; i < cells.size(); i++) {
                if (i > 0) csv.append(',');
                csv.append(csvEscape(cells.get(i)));
            }
            csv.append('\n');
        }
        byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
        java.nio.file.Path dataPath = directory.resolve(resourceName + ".csv");
        Files.write(dataPath, bytes);
        String now = utcNow();
        LocalDate first = LocalDate.ofInstant(Instant.ofEpochMilli(candles.get(0).openTime()), ZoneOffset.UTC);
        LocalDate last = LocalDate.ofInstant(Instant.ofEpochMilli(candles.get(candles.size() - 1).openTime()), ZoneOffset.UTC);
        String coverageStart = first.toString(), coverageEnd = last.toString();

        ArrayNode fields = mapper.createArrayNode();
        for (String column : CANDLE_COLUMNS) {
            String type = column.equals("open_time") || column.equals("close_time") ? "datetime"
                    : column.equals("trades") ? "integer"
                    : List.of("open", "high", "low", "close", "volume", "quote_volume", "taker_buy_base", "taker_buy_quote").contains(column)
                    ? "number" : "string";
            fields.add(mapper.createObjectNode().put("name", column).put("type", type).put("description", FIELD_DOCS.get(column)));
        }
        ObjectNode resource = mapper.createObjectNode().put("name", resourceName).put("path", resourceName + ".csv")
                .put("format", "csv").put("mediatype", "text/csv").put("encoding", "utf-8")
                .put("description", "OHLCV " + symbol + " " + interval + " (1 linha por candle).")
                .put("created", now).put("last_modified", now).put("bytes", bytes.length)
                .put("hash", "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))
                .put("rowcount", candles.size());
        ObjectNode schema = mapper.createObjectNode();
        schema.set("fields", fields);
        schema.set("primaryKey", mapper.createArrayNode().add("open_time"));
        resource.set("schema", schema);

        ObjectNode datapackage = mapper.createObjectNode().put("name", datasetName)
                .put("title", "Binance " + symbol + " " + interval + " OHLCV")
                .put("description", "Candles históricos OHLCV de " + symbol + " no intervalo " + interval
                        + ", coletados da Binance Spot API. Cobertura: " + coverageStart + " a " + coverageEnd + ".")
                .put("owner_org", "binance").put("version", "1.0.0").put("created", now).put("last_modified", now);
        datapackage.set("keywords", mapper.valueToTree(List.of("crypto", "ohlcv", "binance", sym, interval)));
        datapackage.set("licenses", mapper.createArrayNode().add(mapper.createObjectNode()
                .put("name", "binance-terms").put("title", "Binance API Terms of Use")
                .put("path", "https://www.binance.com/en/terms")));
        datapackage.set("sources", mapper.createArrayNode().add(mapper.createObjectNode()
                .put("title", "Binance Spot API · klines").put("path", "https://api.binance.com/api/v3/klines")));
        ObjectNode extras = mapper.createObjectNode().put("symbol", symbol).put("interval", interval)
                .put("coverage_start", coverageStart).put("coverage_end", coverageEnd).put("frequency", interval);
        datapackage.set("extras", extras);
        datapackage.set("resources", mapper.createArrayNode().add(resource));
        java.nio.file.Path packagePath = directory.resolve("datapackage.json");
        mapper.writerWithDefaultPrettyPrinter().writeValue(packagePath.toFile(), datapackage);
        updateCatalog(datasetName, resourceName, sym, interval, bytes.length, candles.size(), now);
        return packagePath.toAbsolutePath().normalize();
    }

    private void updateCatalog(String datasetName, String resourceName, String sym, String interval,
                               int bytes, int rows, String now) throws IOException {
        java.nio.file.Path path = ckanRoot().resolve("catalog.json");
        Files.createDirectories(path.getParent());
        ObjectNode catalog = Files.exists(path) ? (ObjectNode) readJson(path) : mapper.createObjectNode();
        ArrayNode datasets = catalog.path("datasets").isArray() ? (ArrayNode) catalog.path("datasets") : mapper.createArrayNode();
        String id = "binance/" + datasetName;
        ArrayNode updated = mapper.createArrayNode();
        for (JsonNode item : datasets) if (!item.path("id").asText().equals(id)) updated.add(item);
        ObjectNode entry = mapper.createObjectNode().put("id", id).put("name", datasetName)
                .put("title", "Binance " + sym.toUpperCase() + " " + interval + " OHLCV")
                .put("owner_org", "binance").put("version", "1.0.0")
                .put("path", "binance/" + datasetName).put("last_modified", now);
        entry.set("keywords", mapper.valueToTree(List.of("crypto", "ohlcv", "binance", sym, interval)));
        entry.set("resources", mapper.createArrayNode().add(resourceName));
        updated.add(entry);
        List<JsonNode> sorted = new ArrayList<>();
        updated.forEach(sorted::add);
        sorted.sort(Comparator.comparing(item -> item.path("id").asText()));
        catalog.put("updated", now);
        catalog.set("datasets", mapper.valueToTree(sorted));
        mapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), catalog);
    }

    private String utcNow() {
        return OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
                .format(DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssxxx"));
    }

    private static String csvTime(long millis) {
        Instant instant = Instant.ofEpochMilli(millis);
        String timestamp = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
                .withZone(ZoneOffset.UTC).format(instant);
        int micros = instant.getNano() / 1_000;
        if (micros != 0) timestamp += "." + String.format(java.util.Locale.ROOT, "%06d", micros);
        return timestamp + "+00:00";
    }

    private static String csvEscape(String value) {
        if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0)
            return '"' + value.replace("\"", "\"\"") + '"';
        return value;
    }

    private static String optionalText(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? null : value.asText();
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

    private TablePreview readCsv(java.nio.file.Path path, int limit, Charset encoding) throws IOException {
        CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
        try (CSVParser parser = CSVParser.parse(path, encoding, format)) {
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

    private TablePreview readJsonTable(java.nio.file.Path path, int limit, boolean ndjson) throws IOException {
        JsonNode data;
        // CKAN writes a records array under both labels. Accept line records as well.
        try (var parser = mapper.createParser(path.toFile())) {
            var first = parser.nextToken();
            if (ndjson && first != com.fasterxml.jackson.core.JsonToken.START_ARRAY) {
                var items = mapper.createArrayNode();
                while (first != null) {
                    JsonNode item = mapper.readTree(parser);
                    items.add(item);
                    if (items.size() == limit) break;
                    first = parser.nextToken();
                }
                data = items;
            } else {
                if (first == null) throw new IOException("Empty JSON document");
                data = mapper.readTree(parser);
            }
        }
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
