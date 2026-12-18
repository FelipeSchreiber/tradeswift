package com.tradeswift.api;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@QuarkusTest
@QuarkusTestResource(OpenBbHistoryResourceTest.LocalUpstream.class)
public class OpenBbHistoryResourceTest {
    private static final String API = "/api/market-data/openbb/equity/history";

    public static final class LocalUpstream implements QuarkusTestResourceLifecycleManager {
        private HttpServer server;

        @Override public Map<String, String> start() {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            } catch (IOException ex) { throw new IllegalStateException(ex); }
            server.createContext("/", exchange -> {
                int status = 200;
                var uri = exchange.getRequestURI();
                var path = uri.getPath();
                var query = uri.getQuery();
                var broad = path.equals("/broadcast/equity/price/historical");
                boolean expected = (broad || path.equals("/api/v1/equity/price/historical"))
                        && query != null && query.contains("start_date=2026-01-01")
                        && query.contains("end_date=2026-01-04")
                        && (broad ? !query.contains("provider=") : query.contains("provider=yfinance") && query.contains("interval=1d"));
                String body = "";
                if (!expected) { status = 418; body = "invalid upstream call"; }
                else if (query.contains("symbol=REDIRECT")) {
                    status = 302;
                    exchange.getResponseHeaders().set("Location", "/should-not-fetch");
                } else if (query.contains("symbol=FAIL")) { status = 429; body = "non-public upstream text"; }
                else if (query.contains("symbol=LARGE")) { body = "x".repeat(2 * 1024 * 1024 + 1); }
                else {
                    var one = "{\"date\":\"2026-01-03\",\"open\":10,\"high\":13,\"low\":9,\"close\":12}";
                    var two = "{\"date\":\"2026-01-02T00:00:00Z\",\"open\":10,\"high\":12,\"low\":9,\"close\":11,\"volume\":100}";
                    var rows = query.contains("symbol=INVALID") ? one.replace("\"low\":9","\"low\":999")
                        : query.contains("symbol=DUP") ? one + "," + one
                        : query.contains("symbol=EMPTY") ? "" : one + "," + two;
                    body = "{\"provider\":\"" + (broad ? "broadcast" : "yfinance") + "\",\"results\":[" + rows + "]}";
                }
                var bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (var out = exchange.getResponseBody()) { out.write(bytes); }
            });
            server.start();
            var origin = "http://127.0.0.1:" + server.getAddress().getPort();
            return Map.of("tradeswift.openbb.url", origin, "tradeswift.openbb.brazil.url", origin);
        }

        @Override public void stop() { if (server != null) server.stop(0); }
    }

    static io.restassured.specification.RequestSpecification call(String symbol, String provider) {
        return given().queryParam("symbol",symbol).queryParam("provider",provider)
                .queryParam("start_date","2026-01-01").queryParam("end_date","2026-01-04");
    }

    @Test void normalizesOpenBbRows() {
        call("petr4.sa","yfinance").when().get(API).then().statusCode(200)
            .body("source",equalTo("openbb")).body("symbol",equalTo("PETR4.SA"))
            .body("results.date",contains("2026-01-02","2026-01-03"))
            .body("results[0].close",equalTo(11.0f)).body("results[0].volume",equalTo(100.0f))
            .body("results[1].volume",nullValue());
    }

    @Test void routesBroadcastToCompanionWithNoProviderParameter() {
        call("PETR4","broadcast").when().get(API).then().statusCode(200)
            .body("source",equalTo("openbb-brazil")).body("provider",equalTo("broadcast"));
    }

    @Test void rejectsBadInputAndFailsClosedOnUpstreamErrors() {
        call("AAPL&provider=broadcast","yfinance").when().get(API).then().statusCode(400);
        given().queryParam("symbol","PETR4").queryParam("provider","yfinance")
            .queryParam("start_date","2026-02-30").queryParam("end_date","2026-03-02")
            .when().get(API).then().statusCode(400);
        for (var symbol : new String[]{"REDIRECT","INVALID","DUP","LARGE","FAIL"}) {
            call(symbol,"yfinance").when().get(API).then().statusCode(502)
                .body("detail",not(containsString("non-public")));
        }
        call("EMPTY","yfinance").when().get(API).then().statusCode(200).body("results",empty());
    }
}
