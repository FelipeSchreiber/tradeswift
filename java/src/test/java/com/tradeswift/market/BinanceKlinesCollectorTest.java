package com.tradeswift.market;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class BinanceKlinesCollectorTest {
    @Test void pagesNormalizesSortsAndKeepsFirstDuplicateOpenTime() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v3/klines", exchange -> {
            ArrayNode batch = JsonNodeFactory.instance.arrayNode();
            int page = requests.getAndIncrement();
            if (page == 0) {
                for (int i = 0; i < 1000; i++) batch.add(candle(mapper, i * 60_000L, i + 1.0));
            } else {
                batch.add(candle(mapper, 999 * 60_000L, 9999.0));
                batch.add(candle(mapper, 1000 * 60_000L, 1001.0));
            }
            byte[] payload = mapper.writeValueAsBytes(batch);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            exchange.getResponseBody().write(payload);
            exchange.close();
        });
        server.start();
        try {
            var rows = BinanceKlinesCollector.fetchKlines("BTCUSDT", "1m", "1970-01-01", null, null,
                    Duration.ZERO, HttpClient.newHttpClient(), mapper,
                    "http://127.0.0.1:" + server.getAddress().getPort());
            assertEquals(2, requests.get());
            assertEquals(1001, rows.size());
            assertEquals(1000.0, rows.get(999).open());
            assertEquals(60_000_000L, rows.get(1000).openTime());
        } finally {
            server.stop(0);
        }
    }

    @Test void rejectsUnsupportedIntervals() {
        assertThrows(IllegalArgumentException.class, () -> BinanceKlinesCollector.fetchKlines(
                "BTCUSDT", "2w", null, null, 1, Duration.ZERO, HttpClient.newHttpClient(),
                new ObjectMapper(), "http://127.0.0.1:1"));
        assertThrows(IllegalArgumentException.class, () -> BinanceKlinesCollector.fetchKlines(
                "BTCUSDT", "1d", 1.5, null, 1, Duration.ZERO, HttpClient.newHttpClient(),
                new ObjectMapper(), "http://127.0.0.1:1"));
    }

    private static ArrayNode candle(ObjectMapper mapper, long openTime, double price) {
        ArrayNode row = mapper.createArrayNode();
        row.add(openTime).add(Double.toString(price)).add(Double.toString(price + 1))
                .add(Double.toString(price - 1)).add(Double.toString(price)).add("1.0")
                .add(openTime + 59_999).add("1.0").add(1).add("0.5").add("0.5").add("0");
        return row;
    }
}
