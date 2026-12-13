package com.tradeswift.math;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

/** CSV file adapter for the original price/signal backtest wrapper. */
public final class BacktestCsvFiles {
    private BacktestCsvFiles() {}
    private static final CSVFormat CSV = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
            .setIgnoreEmptyLines(true).build();

    public static List<BacktestEngine.BacktestPoint> run(Path priceCsv, Path signalCsv) throws IOException {
        List<PriceRow> prices = new ArrayList<>(); List<SignalRow> signals = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(priceCsv, StandardCharsets.UTF_8, CSV)) {
            require(parser.getHeaderMap(), "date", priceCsv); require(parser.getHeaderMap(), "C", priceCsv);
            for (var row : parser) prices.add(new PriceRow(date(row.get("date")), number(row.get("C"))));
        }
        try (CSVParser parser = CSVParser.parse(signalCsv, StandardCharsets.UTF_8, CSV)) {
            require(parser.getHeaderMap(), "date", signalCsv); require(parser.getHeaderMap(), "signal", signalCsv);
            for (var row : parser) signals.add(new SignalRow(date(row.get("date")), number(row.get("signal"))));
        }
        Map<LocalDate,List<Double>> signalByDate = new LinkedHashMap<>();
        for (SignalRow signal : signals) signalByDate.computeIfAbsent(signal.date(), ignored -> new ArrayList<>()).add(signal.signal());
        List<BacktestEngine.JoinedPoint> joined = new ArrayList<>();
        for (PriceRow price : prices) {
            List<Double> matches = signalByDate.get(price.date());
            if (matches == null || matches.isEmpty()) joined.add(new BacktestEngine.JoinedPoint(price.date(), price.close(), null));
            else for (Double signal : matches) joined.add(new BacktestEngine.JoinedPoint(price.date(), price.close(), signal));
        }
        return BacktestEngine.runJoined(joined);
    }

    public static void write(Path output, List<BacktestEngine.BacktestPoint> rows) throws IOException {
        if (output.toAbsolutePath().getParent() != null) Files.createDirectories(output.toAbsolutePath().getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             var printer = new org.apache.commons.csv.CSVPrinter(writer, CSVFormat.DEFAULT.builder().setHeader(
                     "date", "C", "position", "Market_Return", "strategy_Return", "cumulative_Return").build())) {
            for (var row : rows) printer.printRecord(row.date(), row.close(), row.position(), row.marketReturn(), row.strategyReturn(), row.cumulativeReturn());
        }
    }

    private static void require(Map<String,Integer> headers, String column, Path path) throws IOException {
        if (!headers.containsKey(column)) throw new IOException("Required CSV column '" + column + "' missing from " + path);
    }
    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) return null;
        try { return LocalDate.parse(value.strip()); }
        catch (DateTimeParseException error) { throw new IllegalArgumentException("Invalid backtest date: " + value, error); }
    }
    private static double number(String value) {
        if (value == null || value.isBlank()) return Double.NaN;
        try { return Double.parseDouble(value.strip()); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Invalid backtest number: " + value, error); }
    }
    private record PriceRow(LocalDate date, double close) {}
    private record SignalRow(LocalDate date, double signal) {}
}
