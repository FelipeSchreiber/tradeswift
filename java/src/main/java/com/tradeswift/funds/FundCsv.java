package com.tradeswift.funds;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashSet;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Stream a registry selection or the latest date-suffixed CVM CSV to an explicit output path. */
public final class FundCsv {
    private FundCsv() {}
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
            .setAllowMissingColumnNames(true).build();
    private static final Pattern LINK = Pattern.compile(
            "(?i)<a\\s+[^>]*\\bhref\\s*=\\s*[\"']([a-z0-9_.-]*?([0-9]{4}-[0-9]{2}-[0-9]{2})\\.csv)[\"']");

    private static void filter(Path source, String column, Path selector, String key, CSVPrinter output) throws IOException {
        try (var keys = CSVParser.parse(selector, StandardCharsets.UTF_8, INPUT);
             var records = CSVParser.parse(source, StandardCharsets.UTF_8, INPUT)) {
            if (!keys.getHeaderNames().contains(key) || !records.getHeaderNames().contains(column))
                throw new IllegalArgumentException("missing selection column");
            var ids = new HashSet<String>();
            for (var row : keys) if (!row.get(key).isEmpty()) ids.add(row.get(key));
            output.printRecord(records.getHeaderNames());
            for (var row : records) {
                if (row.size() != records.getHeaderNames().size()) throw new IllegalArgumentException("invalid CSV row width");
                if (ids.contains(row.get(column))) output.printRecord(row);
            }
        }
    }

    private static HttpRequest request(URI url) {
        return HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(120)).GET().build();
    }

    private static void latest(String base, CSVPrinter output) throws IOException, InterruptedException {
        var directory = URI.create(base.endsWith("/") ? base : base + "/");
        try (var client = HttpClient.newHttpClient()) {
            var index = client.send(request(directory), HttpResponse.BodyHandlers.ofString());
            if (index.statusCode() != 200) throw new IOException("CVM listing HTTP " + index.statusCode());
            var links = LINK.matcher(index.body());
            String day = "", name = "";
            while (links.find()) {
                java.time.LocalDate.parse(links.group(2));
                if (links.group(2).compareTo(day) > 0) {
                    day = links.group(2);
                    name = links.group(1);
                }
            }
            if (name.isEmpty()) throw new IllegalArgumentException("no dated CVM CSV links");
            var csv = client.send(request(directory.resolve(name)), HttpResponse.BodyHandlers.ofInputStream());
            try (var body = csv.body()) {
                if (csv.statusCode() != 200) throw new IOException("CVM download HTTP " + csv.statusCode());
                var format = INPUT.builder().setDelimiter(';').build();
                try (var parser = CSVParser.parse(body, StandardCharsets.UTF_8, format)) {
                    if (parser.getHeaderNames().isEmpty()) throw new IllegalArgumentException("empty CVM file");
                    output.printRecord(parser.getHeaderNames());
                    for (var row : parser) {
                        if (row.size() != parser.getHeaderNames().size()) throw new IllegalArgumentException("invalid CVM row width");
                        output.printRecord(row);
                    }
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (!(args.length == 3 && args[0].equals("latest")) &&
            !(args.length == 6 && (args[0].equals("filter") || args[0].equals("cached-filter"))))
            throw new IllegalArgumentException("Usage: FundCsv latest <directory-url> <out> | filter|cached-filter <source> <column> <selector> <key> <out>");
        Path output = Path.of(args[args.length - 1]).toAbsolutePath();
        if (args.length == 6 && Files.exists(output)) {
            for (int i : new int[]{1, 3}) {
                Path input = Path.of(args[i]);
                if (Files.exists(input) && Files.isSameFile(input, output))
                    throw new IllegalArgumentException("input and output must differ");
            }
            if (args[0].equals("cached-filter") && FundIndustryTimeSeries.modifiedToday(output)) return;
        }
        Files.createDirectories(output.getParent());
        Path stage = Files.createTempFile(output.getParent(), ".fund-csv-", ".tmp");
        try {
            try (var printer = new CSVPrinter(Files.newBufferedWriter(stage),
                    CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
                if (args[0].equals("latest")) latest(args[1], printer);
                else filter(Path.of(args[1]), args[2], Path.of(args[3]), args[4], printer);
            }
            Files.move(stage, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(stage);
        }
    }
}
