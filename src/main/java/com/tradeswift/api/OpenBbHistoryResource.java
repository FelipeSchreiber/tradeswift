package com.tradeswift.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Path("/api/market-data/openbb/equity/history")
@Produces(MediaType.APPLICATION_JSON)
public class OpenBbHistoryResource {
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._^-]{0,31}");
    private static final Pattern PROVIDER = Pattern.compile("[a-z][a-z0-9_]{0,31}");
    private static final Pattern DAY = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern DATE_OR_TIME = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}(?:T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](?:\\.[0-9]{1,9})?(?:Z|[+-](?:[01][0-9]|2[0-3]):[0-5][0-9])?)?");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._~+/-]{1,4096}={0,2}");
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_DAYS = 3660;
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(3)).build();
    private static final ObjectReader JSON = new ObjectMapper().reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @ConfigProperty(name = "tradeswift.openbb.url")
    Optional<String> openBbUrl;
    @ConfigProperty(name = "tradeswift.openbb.brazil.url")
    Optional<String> brazilUrl;
    @ConfigProperty(name = "tradeswift.openbb.token")
    Optional<String> openBbToken;
    @ConfigProperty(name = "tradeswift.openbb.brazil.token")
    Optional<String> brazilToken;

    public record Bar(String date, String symbol, double open, double high, double low,
                      double close, Double volume) {}
    public record History(String source, String provider, String symbol, List<Bar> results) {}

    @GET
    public Response history(@QueryParam("symbol") String symbol,
                            @QueryParam("start_date") String start,
                            @QueryParam("end_date") String end,
                            @QueryParam("provider") String provider) {
        if (symbol == null || !SYMBOL.matcher(symbol).matches()
                || provider == null || !PROVIDER.matcher(provider).matches())
            return error(400, "Supply one valid symbol and an explicit provider");
        final LocalDate from;
        final LocalDate to;
        try {
            from = day(start);
            to = day(end);
            if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) > MAX_DAYS)
                return error(400, "Date range must be ordered and span at most 3660 days");
        } catch (IllegalArgumentException e) {
            return error(400, "Supply valid start_date and end_date in YYYY-MM-DD format");
        }
        final boolean brazil = "broadcast".equals(provider);
        final String source = brazil ? "openbb-brazil" : "openbb";
        final String token = (brazil ? brazilToken : openBbToken).orElse("");
        final HttpRequest request;
        symbol = symbol.toUpperCase(Locale.ROOT);
        try {
            String base = (brazil ? brazilUrl : openBbUrl).orElse("");
            URI origin = URI.create(base);
            if (!validOrigin(origin) || (!token.isEmpty()
                    && (!"https".equals(origin.getScheme()) || !TOKEN.matcher(token).matches())))
                return error(503, "The selected OpenBB service is not configured");
            String route = brazil ? "/broadcast/equity/price/historical"
                                 : "/api/v1/equity/price/historical";
            String url = origin.getScheme() + "://" + origin.getRawAuthority() + route
                    + "?symbol=" + URLEncoder.encode(symbol, StandardCharsets.UTF_8)
                    + "&start_date=" + from + "&end_date=" + to
                    + (brazil ? "" : "&provider=" + provider + "&interval=1d");
            var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json").GET();
            if (!token.isEmpty()) builder.header("Authorization", "Bearer " + token);
            request = builder.build();
        } catch (IllegalArgumentException e) {
            return error(503, "The selected OpenBB service is not configured");
        }
        var future = CLIENT.sendAsync(request, unused -> new BoundedBody());
        try {
            var response = future.get(10, TimeUnit.SECONDS);
            if (response.statusCode() != 200)
                return error(502, "OpenBB returned an unsuccessful response");
            return Response.ok(parse(response.body(), source, provider, symbol, from, to))
                    .header("Cache-Control", "no-store").build();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return error(502, "OpenBB request was interrupted");
        } catch (ExecutionException | TimeoutException | IOException | IllegalArgumentException e) {
            return error(502, "OpenBB request failed or returned an invalid response");
        } finally {
            future.cancel(true);
        }
    }

    private static boolean validOrigin(URI uri) {
        return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                && uri.getHost() != null && uri.getPort() != 0 && uri.getPort() <= 65535
                && uri.getUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null
                && ("".equals(uri.getRawPath()) || "/".equals(uri.getRawPath()));
    }

    private static LocalDate day(String value) {
        if (value == null || !DAY.matcher(value).matches()) throw new IllegalArgumentException();
        final LocalDate date;
        try { date = LocalDate.parse(value); }
        catch (java.time.DateTimeException e) { throw new IllegalArgumentException(e); }
        if (date.getYear() < 1) throw new IllegalArgumentException();
        return date;
    }

    private static History parse(byte[] bytes, String source, String provider, String symbol,
                                 LocalDate from, LocalDate to) throws IOException {
        JsonNode body = JSON.readTree(bytes);
        if (body == null || !body.isObject() || !body.path("results").isArray()
                || body.path("results").size() > MAX_DAYS + 1)
            throw new IOException("Invalid result envelope");
        var reportedProvider = body.path("provider");
        if (!reportedProvider.isMissingNode() && !reportedProvider.isNull()
                && (!reportedProvider.isTextual() || !provider.equals(reportedProvider.textValue())))
            throw new IOException("Unexpected result provider");
        var rows = new TreeMap<LocalDate,Bar>();
        for (var row : body.path("results")) {
            var date = row.path("date");
            var reportedSymbol = row.path("symbol");
            if (!date.isTextual() || !DATE_OR_TIME.matcher(date.textValue()).matches()
                    || (!reportedSymbol.isMissingNode() && !reportedSymbol.isNull()
                        && (!reportedSymbol.isTextual() || !symbol.equalsIgnoreCase(reportedSymbol.textValue()))))
                throw new IOException("Invalid bar identity");
            var d = day(date.textValue().substring(0, 10));
            if (d.isBefore(from) || d.isAfter(to) || rows.containsKey(d))
                throw new IOException("Bar outside range or duplicated");
            var volume = row.path("volume");
            double open = number(row.path("open")), high = number(row.path("high"));
            double low = number(row.path("low")), close = number(row.path("close"));
            Double quantity = volume.isMissingNode() || volume.isNull() ? null : number(volume);
            if (open <= 0 || high <= 0 || low <= 0 || close <= 0
                    || high < Math.max(open, close) || low > Math.min(open, close)
                    || (quantity != null && quantity < 0)) throw new IOException("Invalid OHLCV");
            rows.put(d, new Bar(d.toString(), symbol, open, high, low, close, quantity));
        }
        return new History(source, provider, symbol, List.copyOf(rows.values()));
    }

    private static double number(JsonNode value) throws IOException {
        if (!value.isNumber() || !Double.isFinite(value.doubleValue()))
            throw new IOException("Invalid numeric value");
        return value.doubleValue();
    }

    private static Response error(int status, String detail) {
        return Response.status(status).entity(Map.of("detail", detail)).build();
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> inner = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long count;
        public CompletionStage<byte[]> getBody() { return inner.getBody(); }
        public void onSubscribe(Flow.Subscription value) { subscription = value; inner.onSubscribe(value); }
        public void onNext(List<ByteBuffer> items) {
            for (var item : items) count += item.remaining();
            if (count > MAX_BYTES) {
                subscription.cancel();
                inner.onError(new IOException("OpenBB response exceeded byte limit"));
            } else inner.onNext(items);
        }
        public void onError(Throwable error) { inner.onError(error); }
        public void onComplete() { inner.onComplete(); }
    }
}
