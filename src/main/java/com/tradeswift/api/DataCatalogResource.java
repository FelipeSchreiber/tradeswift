package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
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
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15)).build();
    private static final int BINANCE_PAGE_LIMIT = 1000;
    private static final Map<String, Long> INTERVAL_MILLIS = Map.ofEntries(
            Map.entry("1m", 60_000L), Map.entry("3m", 180_000L), Map.entry("5m", 300_000L),
            Map.entry("15m", 900_000L), Map.entry("30m", 1_800_000L), Map.entry("1h", 3_600_000L),
            Map.entry("2h", 7_200_000L), Map.entry("4h", 14_400_000L), Map.entry("6h", 21_600_000L),
            Map.entry("8h", 28_800_000L), Map.entry("12h", 43_200_000L), Map.entry("1d", 86_400_000L),
            Map.entry("3d", 259_200_000L), Map.entry("1w", 604_800_000L));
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
            List<Candle> candles = fetchCandles(symbol, interval, start, end, limit);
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

    private List<Candle> fetchCandles(String symbol, String interval, String start,
                                     String end, Integer limit) throws IOException, InterruptedException {
        if (!symbol.matches("[A-Za-z0-9_]{1,30}")) throw new IllegalArgumentException("Invalid Binance symbol");
        Long step = INTERVAL_MILLIS.get(interval);
        if (step == null) throw new IllegalArgumentException("Intervalo inválido: '" + interval + "'");
        Long startMs = toEpochMillis(start);
        Long endMs = toEpochMillis(end);
        if (startMs == null && limit != null) {
            long anchor = endMs == null ? System.currentTimeMillis() : endMs;
            startMs = anchor - limit * step;
        }
        List<Candle> rows = new ArrayList<>();
        Long cursor = startMs;
        while (true) {
            StringBuilder url = new StringBuilder(binanceApiBase()).append("/api/v3/klines?symbol=")
                    .append(URLEncoder.encode(symbol, StandardCharsets.UTF_8))
                    .append("&interval=").append(URLEncoder.encode(interval, StandardCharsets.UTF_8))
                    .append("&limit=").append(BINANCE_PAGE_LIMIT);
            if (cursor != null) url.append("&startTime=").append(cursor);
            if (endMs != null) url.append("&endTime=").append(endMs);
            HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(url.toString()))
                    .timeout(Duration.ofSeconds(15)).header("User-Agent", "tradeswift")
                    .GET().build();
            HttpResponse<String> response = HTTP.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IOException("Binance API HTTP " + response.statusCode() + ": " + response.body());
            JsonNode batch = mapper.readTree(response.body());
            if (!batch.isArray()) throw new IOException("Resposta inválida da Binance.");
            if (batch.isEmpty()) break;
            for (JsonNode raw : batch) {
                if (!raw.isArray() || raw.size() < 12) throw new IOException("Kline inválida recebida da Binance.");
                rows.add(new Candle(raw.get(0).asLong(), raw.get(1).asText(), raw.get(2).asText(),
                        raw.get(3).asText(), raw.get(4).asText(), raw.get(5).asText(),
                        raw.get(6).asLong(), raw.get(7).asText(), raw.get(8).asLong(),
                        raw.get(9).asText(), raw.get(10).asText()));
            }
            if (limit != null && start == null && rows.size() >= limit) break;
            if (batch.size() < BINANCE_PAGE_LIMIT) break;
            cursor = batch.get(batch.size() - 1).get(0).asLong() + step;
            if (endMs != null && cursor > endMs) break;
            Thread.sleep(200);
        }
        rows.sort(Comparator.comparingLong(Candle::openTime));
        Map<Long, Candle> unique = new LinkedHashMap<>();
        for (Candle candle : rows) unique.put(candle.openTime(), candle);
        rows = new ArrayList<>(unique.values());
        if (limit != null && rows.size() > limit) rows = new ArrayList<>(rows.subList(rows.size() - limit, rows.size()));
        return rows;
    }

    private static String binanceApiBase() {
        String configured = System.getenv("TRADESWIFT_BINANCE_API");
        if (configured == null || configured.isBlank()) configured = System.getProperty("tradeswift.binance.api", "https://api.binance.com");
        while (configured.endsWith("/")) configured = configured.substring(0, configured.length() - 1);
        return configured;
    }

    private Long toEpochMillis(String value) {
        if (value == null) return null;
        try { return Instant.parse(value).toEpochMilli(); } catch (Exception ignored) { }
        try { return OffsetDateTime.parse(value).toInstant().toEpochMilli(); } catch (Exception ignored) { }
        try { return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli(); } catch (Exception ignored) { }
        try { return LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(); }
        catch (Exception ex) { throw new IllegalArgumentException("Invalid ISO datetime: " + value); }
    }

    private static Integer parseLimit(String value) {
        try { return Integer.valueOf(value); } catch (NumberFormatException ex) { return null; }
    }

    private java.nio.file.Path writeBinancePackage(String symbol, String interval, List<Candle> candles) throws Exception {
        String sym = symbol.toLowerCase();
        String ival = interval.toLowerCase();
        String datasetName = "binance-" + sym + "-" + ival;
        String resourceName = sym + "-" + ival;
        java.nio.file.Path directory = datasetDir("binance", datasetName);
        Files.createDirectories(directory);
        StringBuilder csv = new StringBuilder(String.join(",", CANDLE_COLUMNS)).append('\n');
        for (Candle candle : candles) {
            List<String> cells = List.of(symbol, interval, csvTime(candle.openTime()), numberString(candle.open()), numberString(candle.high()),
                    numberString(candle.low()), numberString(candle.close()), numberString(candle.volume()), csvTime(candle.closeTime()), numberString(candle.quoteVolume()),
                    Long.toString(candle.trades()), numberString(candle.takerBuyBase()), numberString(candle.takerBuyQuote()));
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

    private static String numberString(String value) {
        return Double.toString(Double.parseDouble(value));
    }

    private static String optionalText(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? null : value.asText();
    }

    private record Candle(long openTime, String open, String high, String low, String close,
                          String volume, long closeTime, String quoteVolume, long trades,
                          String takerBuyBase, String takerBuyQuote) {}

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
