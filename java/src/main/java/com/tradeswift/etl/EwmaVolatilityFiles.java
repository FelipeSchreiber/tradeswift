package com.tradeswift.etl;

import com.tradeswift.math.EwmaVolatility;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** File workflow for strategies/indicators/signals_others/volatility.py. */
public final class EwmaVolatilityFiles {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    public record VolatilityPoint(String date, Double close, Double volatility) {}
    private EwmaVolatilityFiles() {}

    public static List<VolatilityPoint> run(Path inputCsv, Path outputCsv, int span) throws IOException {
        List<String> dates = new ArrayList<>();
        List<Double> closes = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(inputCsv, StandardCharsets.UTF_8, INPUT)) {
            var headers = parser.getHeaderNames();
            int date = headers.indexOf("date"), close = headers.indexOf("C");
            if (date < 0 || close < 0) throw new IllegalArgumentException("Price CSV must contain date and C columns: " + inputCsv);
            for (var row : parser) {
                dates.add(normalizeDate(row.get(date)));
                closes.add(parseNumber(row.get(close)));
            }
        }
        double[] values = closes.stream().mapToDouble(v -> v == null ? Double.NaN : v).toArray();
        double[] volatility = EwmaVolatility.calculate(values, span);
        List<VolatilityPoint> points = new ArrayList<>(dates.size());
        for (int i = 0; i < dates.size(); i++)
            points.add(new VolatilityPoint(dates.get(i), closes.get(i), Double.isFinite(volatility[i]) ? volatility[i] : null));
        if (outputCsv.getParent() != null) Files.createDirectories(outputCsv.getParent());
        try (var writer = Files.newBufferedWriter(outputCsv, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "C", "Volatility").setRecordSeparator("\n").build())) {
            for (var point : points) printer.printRecord(point.date(), point.close(), point.volatility());
        }
        return points;
    }

    public static List<VolatilityPoint> runAssetDirectories(Path priceDirectory, Path signalDirectory,
                                                             String asset, int span) throws IOException {
        if (asset == null || !asset.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("Invalid asset name: " + asset);
        return run(priceDirectory.resolve("price_data_" + asset + ".csv"),
                signalDirectory.resolve(asset + "_ewma_vol.csv"), span);
    }

    private static Double parseNumber(String raw) {
        String value = raw.strip();
        if (value.isEmpty() || value.equalsIgnoreCase("nan") || value.equalsIgnoreCase("na")) return null;
        try { return Double.parseDouble(value); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Invalid close value: " + raw, error); }
    }

    private static String normalizeDate(String raw) {
        String date = raw.strip();
        try { return LocalDate.parse(date).toString(); } catch (DateTimeParseException ignored) { }
        try { return OffsetDateTime.parse(date).toLocalDate().toString(); } catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(date.replace(' ', 'T')).toLocalDate().toString(); }
        catch (DateTimeParseException error) { throw new IllegalArgumentException("Invalid price date: " + raw, error); }
    }
}
