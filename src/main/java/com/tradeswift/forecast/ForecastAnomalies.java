package com.tradeswift.forecast;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Data-processing portion of forecasting_returns/kit_brasil_forecast_to_anomaly.py. */
public final class ForecastAnomalies {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private static final List<String> ASSETS = List.of("di", "ibov", "usdbrl");
    private ForecastAnomalies() {}

    public record Flag(String date, int anomaly) {}
    public record Summary(String date, int di, int ibov, int usdbrl, int total) {}

    public static List<Flag> compare(List<ForecastConsensus.Prediction> predictions,
                                     List<ForecastConsensus.Prediction> returns) {
        Map<String, Double> actualByDate = new HashMap<>();
        for (var row : returns) {
            if (actualByDate.putIfAbsent(row.date(), row.predicted()) != null)
                throw new IllegalArgumentException("Duplicate return date: " + row.date());
        }
        List<Flag> flags = new ArrayList<>();
        for (var row : predictions) {
            if (row.predicted() == null) continue;
            Double actual = actualByDate.get(row.date());
            if (actual == null) continue;
            int positive = actual > 0 ? 1 : 0;
            flags.add(new Flag(row.date(), row.predicted() == positive ? 1 : 0));
        }
        return flags;
    }

    public static List<Summary> run(Path forecastDirectory, Path priceDirectory) throws IOException {
        Map<String, Map<String, Integer>> byAsset = new TreeMap<>();
        for (String asset : ASSETS) {
            var flags = compare(read(forecastDirectory.resolve("market_forecast_" + asset + ".csv"), "predicted"),
                    read(priceDirectory.resolve("returns_data_" + asset + ".csv"), "return"));
            Map<String, Integer> values = new TreeMap<>();
            for (Flag flag : flags) {
                if (values.putIfAbsent(flag.date(), flag.anomaly()) != null) throw new IllegalArgumentException("Duplicate joined forecast date: " + flag.date());
            }
            byAsset.put(asset, values);
            Path output = priceDirectory.resolve("anomaly_" + asset + ".csv");
            try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
                 CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
                printer.printRecord("date", "anomaly_" + asset);
                for (var entry : values.entrySet()) printer.printRecord(entry.getKey(), entry.getValue());
            }
        }
        Map<String, Summary> complete = new TreeMap<>();
        for (var entry : byAsset.get("di").entrySet()) {
            String date = entry.getKey();
            Integer ibov = byAsset.get("ibov").get(date), usdbrl = byAsset.get("usdbrl").get(date);
            if (ibov != null && usdbrl != null) complete.put(date,
                    new Summary(date, entry.getValue(), ibov, usdbrl, entry.getValue() + ibov + usdbrl));
        }
        Path output = priceDirectory.resolve("combined_anomalies.csv");
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord("date", "anomaly_di", "anomaly_ibov", "anomaly_usdbrl", "total_anomalies");
            for (Summary row : complete.values()) printer.printRecord(row.date(), row.di(), row.ibov(), row.usdbrl(), row.total());
        }
        return List.copyOf(complete.values());
    }

    private static List<ForecastConsensus.Prediction> read(Path path, String valueColumn) throws IOException {
        List<ForecastConsensus.Prediction> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(path, StandardCharsets.UTF_8, INPUT)) {
            Integer date = parser.getHeaderMap().get("date"), value = parser.getHeaderMap().get(valueColumn);
            if (date == null || value == null) throw new IllegalArgumentException("CSV must contain date and " + valueColumn + " columns: " + path);
            for (var row : parser) {
                String raw = row.get(value).strip();
                Double number = raw.isEmpty() || raw.equalsIgnoreCase("nan") || raw.equalsIgnoreCase("na") ? null : parse(raw, path);
                rows.add(new ForecastConsensus.Prediction(row.get(date), number));
            }
        }
        return rows;
    }

    private static double parse(String raw, Path path) {
        try { return Double.parseDouble(raw); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Invalid numeric value in " + path + ": " + raw, error); }
    }
}
