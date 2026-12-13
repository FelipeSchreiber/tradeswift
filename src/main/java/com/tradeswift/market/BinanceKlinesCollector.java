package com.tradeswift.market;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Typed Java port of {@code data.collectors.market.binance.fetch_klines}. */
public final class BinanceKlinesCollector {
    private static final int MAX_PAGE_SIZE = 1000;
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z0-9_]{1,30}");
    private static final Map<String, Long> INTERVAL_MILLIS = Map.ofEntries(
            Map.entry("1m", 60_000L), Map.entry("3m", 180_000L), Map.entry("5m", 300_000L),
            Map.entry("15m", 900_000L), Map.entry("30m", 1_800_000L), Map.entry("1h", 3_600_000L),
            Map.entry("2h", 7_200_000L), Map.entry("4h", 14_400_000L), Map.entry("6h", 21_600_000L),
            Map.entry("8h", 28_800_000L), Map.entry("12h", 43_200_000L), Map.entry("1d", 86_400_000L),
            Map.entry("3d", 259_200_000L), Map.entry("1w", 604_800_000L));
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    private BinanceKlinesCollector() {}

    /** One normalized Binance candle; prices and volumes are float64-compatible values. */
    public record Kline(String symbol, String interval, long openTime, double open, double high,
                        double low, double close, double volume, long closeTime, double quoteVolume,
                        long trades, double takerBuyBase, double takerBuyQuote) {}

    public static List<Kline> fetchKlines(String symbol, String interval, Object start, Object end,
                                           Integer limit) throws IOException, InterruptedException {
        return fetchKlines(symbol, interval, start, end, limit, Duration.ofMillis(200), HTTP,
                new ObjectMapper(), apiBase());
    }

    /** Injectable transport and base URL keep pagination testable without live Binance access. */
    public static List<Kline> fetchKlines(String symbol, String interval, Object start, Object end,
                                           Integer limit, Duration pause, HttpClient client,
                                           ObjectMapper mapper, String apiBase)
            throws IOException, InterruptedException {
        if (symbol == null || !SYMBOL.matcher(symbol).matches())
            throw new IllegalArgumentException("Invalid Binance symbol");
        Long step = INTERVAL_MILLIS.get(interval);
        if (step == null) throw new IllegalArgumentException("Intervalo inválido: '" + interval + "'");
        Long startMillis = toEpochMillis(start), endMillis = toEpochMillis(end);
        if (startMillis == null && limit != null) {
            long anchor = endMillis == null ? System.currentTimeMillis() : endMillis;
            startMillis = anchor - (long) limit * step;
        }
        List<Kline> rows = new ArrayList<>();
        Long cursor = startMillis;
        String base = apiBase == null ? "https://api.binance.com" : apiBase;
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        while (true) {
            StringBuilder url = new StringBuilder(base).append("/api/v3/klines?symbol=")
                    .append(URLEncoder.encode(symbol, StandardCharsets.UTF_8))
                    .append("&interval=").append(URLEncoder.encode(interval, StandardCharsets.UTF_8))
                    .append("&limit=").append(MAX_PAGE_SIZE);
            if (cursor != null) url.append("&startTime=").append(cursor);
            if (endMillis != null) url.append("&endTime=").append(endMillis);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url.toString()))
                    .timeout(Duration.ofSeconds(15)).header("User-Agent", "tradeswift").GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IOException("Binance API HTTP " + response.statusCode() + ": " + response.body());
            JsonNode batch = mapper.readTree(response.body());
            if (!batch.isArray()) throw new IOException("Resposta inválida da Binance.");
            if (batch.isEmpty()) break;
            for (JsonNode raw : batch) {
                if (!raw.isArray() || raw.size() < 12) throw new IOException("Kline inválida recebida da Binance.");
                rows.add(new Kline(symbol, interval, raw.get(0).asLong(), raw.get(1).asDouble(),
                        raw.get(2).asDouble(), raw.get(3).asDouble(), raw.get(4).asDouble(), raw.get(5).asDouble(),
                        raw.get(6).asLong(), raw.get(7).asDouble(), raw.get(8).asLong(),
                        raw.get(9).asDouble(), raw.get(10).asDouble()));
            }
            if (limit != null && start == null && rows.size() >= limit) break;
            if (batch.size() < MAX_PAGE_SIZE) break;
            cursor = batch.get(batch.size() - 1).get(0).asLong() + step;
            if (endMillis != null && cursor > endMillis) break;
            if (!pause.isZero() && !pause.isNegative())
                Thread.sleep(pause.toMillis(), pause.toNanosPart() % 1_000_000);
        }
        rows.sort(Comparator.comparingLong(Kline::openTime));
        Map<Long, Kline> unique = new LinkedHashMap<>();
        for (Kline row : rows) unique.putIfAbsent(row.openTime(), row);
        rows = new ArrayList<>(unique.values());
        if (limit != null && rows.size() > Math.abs((long) limit)) {
            int boundary = limit >= 0 ? rows.size() - limit : rows.size() + limit;
            rows = new ArrayList<>(limit >= 0 ? rows.subList(Math.max(0, boundary), rows.size())
                    : rows.subList(0, Math.max(0, boundary)));
        } else if (limit != null && limit < 0) {
            rows = new ArrayList<>(rows.subList(0, Math.max(0, rows.size() + limit)));
        }
        return List.copyOf(rows);
    }

    private static Long toEpochMillis(Object value) {
        if (value == null) return null;
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
            return ((Number) value).longValue();
        if (value instanceof java.math.BigInteger integer) return integer.longValueExact();
        if (value instanceof Number) throw new IllegalArgumentException("Epoch milliseconds must be an integer");
        if (value instanceof Instant instant) return instant.toEpochMilli();
        if (value instanceof java.util.Date date) return date.getTime();
        if (value instanceof OffsetDateTime dateTime) return dateTime.toInstant().toEpochMilli();
        if (value instanceof LocalDateTime dateTime) return dateTime.toInstant(ZoneOffset.UTC).toEpochMilli();
        if (value instanceof LocalDate date) return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        String text = value.toString();
        try { return Instant.parse(text).toEpochMilli(); } catch (Exception ignored) { }
        try { return OffsetDateTime.parse(text).toInstant().toEpochMilli(); } catch (Exception ignored) { }
        try { return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli(); } catch (Exception ignored) { }
        try { return LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(); }
        catch (Exception error) { throw new IllegalArgumentException("Invalid ISO datetime: " + text); }
    }

    private static String apiBase() {
        String configured = System.getenv("TRADESWIFT_BINANCE_API");
        if (configured == null || configured.isBlank())
            configured = System.getProperty("tradeswift.binance.api", "https://api.binance.com");
        return configured;
    }
}
