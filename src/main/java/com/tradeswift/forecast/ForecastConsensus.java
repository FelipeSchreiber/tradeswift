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
    public record NumericRow(String date, List<Double> values, int nonNumericCount) {
        public NumericRow(String date, List<Double> values) { this(date, values, 0); }
    }

    private static final java.util.Set<String> MISSING = java.util.Set.of(
            "", "#N/A", "#N/A N/A", "#NA", "-1.#IND", "-1.#QNAN", "-NaN", "-nan",
            "1.#IND", "1.#QNAN", "<NA>", "N/A", "NA", "NULL", "NaN", "None", "n/a", "nan", "null");
    public record Consensus(String date, int count, double sum, Integer signal) {}

    public static List<Consensus> combine(List<Prediction> di, List<Prediction> ibov, List<Prediction> usdbrl) {
        return combineNumeric(List.of(toNumeric(di), toNumeric(ibov), toNumeric(usdbrl)));
    }

    private static List<NumericRow> toNumeric(List<Prediction> predictions) {
        return predictions.stream().map(row -> new NumericRow(row.date(), java.util.Collections.singletonList(row.predicted()))).toList();
    }

    public static List<Consensus> combineNumeric(List<List<NumericRow>> assets) {
        Map<String, double[]> byDate = new TreeMap<>();
        for (List<NumericRow> asset : assets) {
            Map<String, Boolean> seen = new java.util.HashMap<>();
            for (NumericRow row : asset) {
                if (seen.putIfAbsent(row.date(), true) != null)
                    throw new IllegalArgumentException("Duplicate forecast date: " + row.date());
                double[] totals = byDate.computeIfAbsent(row.date(), ignored -> new double[2]);
                totals[0] += row.nonNumericCount();
                for (Double value : row.values()) if (value != null && !value.isNaN()) {
                    totals[0] += 1;
                    totals[1] += value;
                }
            }
        }
        List<Consensus> result = new ArrayList<>();
        for (var entry : byDate.entrySet()) {
            int count = (int) entry.getValue()[0];
            double sum = entry.getValue()[1];
            Integer signal = count == 3 ? (sum == 3.0 ? 1 : -1) : null;
            result.add(new Consensus(entry.getKey(), count, sum, signal));
        }
        return result;
    }

    public static List<Consensus> run(Path di, Path ibov, Path usdbrl, Path output) throws IOException {
        return run(di, ibov, usdbrl, output, null);
    }

    public static List<Consensus> run(Path di, Path ibov, Path usdbrl, Path output, Path history) throws IOException {
        if (history != null && history.toAbsolutePath().normalize().equals(output.toAbsolutePath().normalize()))
            throw new IllegalArgumentException("Forecast history and signal outputs must differ");
        var rows = combineNumeric(List.of(readNumeric(di), readNumeric(ibov), readNumeric(usdbrl)));
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord("date", "count", "sum", "signal");
            for (Consensus row : rows) if (row.signal() != null)
                printer.printRecord(row.date(), row.count(), row.sum(), row.signal());
        }
        if (history != null) {
            if (history.getParent() != null) Files.createDirectories(history.getParent());
            try (var printer = new CSVPrinter(Files.newBufferedWriter(history, StandardCharsets.UTF_8), CSVFormat.DEFAULT)) {
                printer.printRecord("date", "count", "sum");
                for (Consensus row : rows) printer.printRecord(row.date(), row.count(), row.sum());
            }
        }
        return rows;
    }

    private static List<NumericRow> readNumeric(Path input) throws IOException {
        List<NumericRow> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(input, StandardCharsets.UTF_8, INPUT)) {
            Map<String, Integer> header = parser.getHeaderMap();
            Integer date = header.get("date");
            if (date == null) throw new IllegalArgumentException("Forecast CSV must contain a date column: " + input);
            List<org.apache.commons.csv.CSVRecord> records = parser.getRecords();
            List<Integer> numericColumns = new ArrayList<>(), otherColumns = new ArrayList<>();
            for (var column : header.entrySet()) {
                if (column.getKey().equals("date")) continue;
                boolean numeric = true;
                for (var record : records) {
                    String raw = record.get(column.getValue()).strip();
                    if (!MISSING.contains(raw)) {
                        try { Double.parseDouble(raw); } catch (NumberFormatException error) { numeric = false; break; }
                    }
                }
                (numeric ? numericColumns : otherColumns).add(column.getValue());
            }
            for (var row : records) {
                List<Double> values = new ArrayList<>();
                for (int column : numericColumns) {
                    String raw = row.get(column).strip();
                    values.add(MISSING.contains(raw)
                            ? null : parse(raw, input));
                }
                int other = 0;
                for (int column : otherColumns) if (!MISSING.contains(row.get(column))) other++;
                rows.add(new NumericRow(row.get(date), values, other));
            }
        }
        return rows;
    }

    private static double parse(String value, Path input) {
        try { return Double.parseDouble(value); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Invalid prediction in " + input + ": " + value, error); }
    }
}
