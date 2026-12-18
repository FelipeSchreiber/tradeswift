package com.tradeswift.etl;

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

/** CSV adapter for etl.get_or_generate_data.convert_data.turn_daily_into_returns. */
public final class DailyReturnsFiles {
    private static final CSVFormat CSV = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private DailyReturnsFiles() {}

    public static List<DailyReturns.ReturnPoint> runAsset(Path signalDataDirectory, String asset) throws IOException {
        if (asset == null || !asset.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Invalid asset name: " + asset);
        return run(signalDataDirectory.resolve("price_data_" + asset + ".csv"),
                signalDataDirectory.resolve("returns_data_" + asset + ".csv"));
    }

    public static List<DailyReturns.ReturnPoint> run(Path input, Path output) throws IOException {
        List<DailyReturns.PricePoint> prices = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(input, StandardCharsets.UTF_8, CSV)) {
            Integer dateColumn = parser.getHeaderMap().get("date");
            Integer closeColumn = parser.getHeaderMap().get("C");
            if (dateColumn == null || closeColumn == null) throw new IllegalArgumentException("Price CSV must contain date and C columns: " + input);
            for (var row : parser) {
                String date = normalizeDate(row.get(dateColumn));
                String rawClose = row.get(closeColumn).strip();
                Double close = rawClose.isEmpty() || rawClose.equalsIgnoreCase("nan") || rawClose.equalsIgnoreCase("na") ? null : parseNumber(rawClose);
                prices.add(new DailyReturns.PricePoint(date, close));
            }
        }
        List<DailyReturns.ReturnPoint> returns = DailyReturns.calculate(prices);
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord("date", "return");
            for (var point : returns) printer.printRecord(point.date(), point.value());
        }
        return returns;
    }

    private static double parseNumber(String value) {
        try { return Double.parseDouble(value); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Invalid close value: " + value, error); }
    }

    private static String normalizeDate(String value) {
        String date = value.strip();
        try { return LocalDate.parse(date).toString(); }
        catch (DateTimeParseException ignored) { }
        try { return OffsetDateTime.parse(date).toLocalDate().toString(); }
        catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(date.replace(' ', 'T')).toLocalDate().toString(); }
        catch (DateTimeParseException error) { throw new IllegalArgumentException("Invalid price date: " + value, error); }
    }
}
