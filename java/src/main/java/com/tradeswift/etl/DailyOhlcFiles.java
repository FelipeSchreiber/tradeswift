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

/** File workflow from convert_to_daily.py, including its source high/low inversion. */
public final class DailyOhlcFiles {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
            .setIgnoreEmptyLines(true).build();
    private DailyOhlcFiles() {}

    public static List<DailyOhlc.Bar> run(Path input, Path output) throws IOException {
        List<DailyOhlc.Tick> ticks = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(input, StandardCharsets.UTF_8, INPUT)) {
            var header = parser.getHeaderMap();
            for (String required : List.of("timestamp", "O", "H", "L", "C"))
                if (!header.containsKey(required)) throw new IllegalArgumentException("OHLC CSV must contain timestamp, O, H, L and C columns: " + input);
            for (var row : parser) {
                String timestamp = row.get("timestamp").strip();
                String date = date(timestamp);
                Double oldHigh = numeric(row.get("H")), oldLow = numeric(row.get("L"));
                // The reference workflow swaps H and L before grouping.
                ticks.add(new DailyOhlc.Tick(date, timestamp, numeric(row.get("O")), oldLow, oldHigh, numeric(row.get("C"))));
            }
        }
        List<DailyOhlc.Bar> bars = DailyOhlc.aggregate(ticks);
        for (var bar : bars)
            if (bar.low() == null || bar.close() == null || !(bar.low() <= bar.close()))
                throw new IllegalStateException("There is close higher than low.");
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord("date", "O", "H", "L", "C");
            for (var bar : bars) printer.printRecord(bar.date(), bar.open(), bar.high(), bar.low(), bar.close());
        }
        return bars;
    }

    private static Double numeric(String value) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty() || text.equalsIgnoreCase("nan") || text.equalsIgnoreCase("na")) return null;
        try { double parsed = Double.parseDouble(text); return Double.isFinite(parsed) ? parsed : null; }
        catch (NumberFormatException ignored) { return null; }
    }

    private static String date(String timestamp) {
        try { return OffsetDateTime.parse(timestamp).toLocalDate().toString(); }
        catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(timestamp.replace(' ', 'T')).toLocalDate().toString(); }
        catch (DateTimeParseException ignored) { }
        try { return LocalDate.parse(timestamp).toString(); }
        catch (DateTimeParseException error) { throw new IllegalArgumentException("Invalid timestamp: " + timestamp, error); }
    }
}
