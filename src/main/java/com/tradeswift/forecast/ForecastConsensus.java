package com.tradeswift.forecast;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Data-processing core of forecasting_returns/convertion_kit_brasil_into_one.py. */
public final class ForecastConsensus {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private ForecastConsensus() {}

    public record Prediction(String date, Double predicted) {}
    public record Consensus(String date, int count, double sum, Integer signal) {}

    public static List<Consensus> combine(List<Prediction> di, List<Prediction> ibov, List<Prediction> usdbrl) {
        Map<String, Double[]> byDate = new TreeMap<>();
        List<List<Prediction>> assets = List.of(di, ibov, usdbrl);
        for (int asset = 0; asset < assets.size(); asset++) {
            for (Prediction prediction : assets.get(asset)) {
                Double[] values = byDate.computeIfAbsent(prediction.date(), ignored -> new Double[3]);
                if (values[asset] != null) throw new IllegalArgumentException("Duplicate forecast date: " + prediction.date());
                values[asset] = prediction.predicted();
            }
        }
        List<Consensus> result = new ArrayList<>();
        for (var entry : byDate.entrySet()) {
            int count = 0;
            double sum = 0;
            for (Double value : entry.getValue()) if (value != null && !value.isNaN()) { count++; sum += value; }
            Integer signal = count == 3 ? (sum == 3.0 ? 1 : -1) : null;
            result.add(new Consensus(entry.getKey(), count, sum, signal));
        }
        return result;
    }

    public static List<Consensus> run(Path di, Path ibov, Path usdbrl, Path output) throws IOException {
        var rows = combine(read(di), read(ibov), read(usdbrl));
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord("date", "count", "sum", "signal");
            for (Consensus row : rows) if (row.signal() != null)
                printer.printRecord(row.date(), row.count(), row.sum(), row.signal());
        }
        return rows;
    }

    private static List<Prediction> read(Path input) throws IOException {
        List<Prediction> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(input, StandardCharsets.UTF_8, INPUT)) {
            Map<String, Integer> header = parser.getHeaderMap();
            Integer date = header.get("date"), predicted = header.get("predicted");
            if (date == null || predicted == null) throw new IllegalArgumentException("Forecast CSV must contain date and predicted columns: " + input);
            for (var row : parser) {
                String raw = row.get(predicted).strip();
                Double value = raw.isEmpty() || raw.equalsIgnoreCase("nan") || raw.equalsIgnoreCase("na") ? null : parse(raw, input);
                rows.add(new Prediction(row.get(date), value));
            }
        }
        return rows;
    }

    private static double parse(String value, Path input) {
        try { return Double.parseDouble(value); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Invalid prediction in " + input + ": " + value, error); }
    }
}
