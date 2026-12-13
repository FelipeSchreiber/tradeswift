package com.tradeswift.forecast;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Data-processing portion of forecasting_returns/kit_brasil_forecast_to_anomaly.py. */
public final class ForecastAnomalies {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private static final CSVFormat ASSET_OUTPUT = CSVFormat.DEFAULT.builder().setQuote(null).build();
    private static final List<String> ASSETS = List.of("di", "ibov", "usdbrl");
    private ForecastAnomalies() {}

    public record Flag(String date, int anomaly) {}
    public record Summary(String date, int di, int ibov, int usdbrl, int total) {}

    public static List<Flag> compare(List<ForecastConsensus.Prediction> predictions,
                                     List<ForecastConsensus.Prediction> returns) {
        Map<String, List<Double>> actualByDate = new HashMap<>();
        for (var row : returns) {
            actualByDate.computeIfAbsent(row.date(), ignored -> new ArrayList<>()).add(row.predicted());
        }
        List<Flag> flags = new ArrayList<>();
        for (var row : predictions) {
            List<Double> actuals = actualByDate.get(row.date());
            if (actuals == null) continue;
            for (Double actual : actuals) {
                int positive = actual != null && actual > 0 ? 1 : 0;
                // pandas compares NaN as unequal, so it remains in the join with anomaly 0.
                flags.add(new Flag(row.date(), row.predicted() != null && row.predicted() == positive ? 1 : 0));
            }
        }
        return flags;
    }

    public static List<Summary> run(Path forecastDirectory, Path priceDirectory) throws IOException {
        Map<String, List<Flag>> byAsset = new LinkedHashMap<>();
        for (String asset : ASSETS) {
            var flags = compare(read(forecastDirectory.resolve("market_forecast_" + asset + ".csv"), "predicted"),
                    read(priceDirectory.resolve("returns_data_" + asset + ".csv"), "return"));
            byAsset.put(asset, flags);
            Path output = priceDirectory.resolve("anomaly_" + asset + ".csv");
            try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
                 CSVPrinter printer = new CSVPrinter(writer, ASSET_OUTPUT)) {
                printer.printRecord("", "date", "anomaly_" + asset);
                for (int i = 0; i < flags.size(); i++) {
                    var flag = flags.get(i);
                    printer.printRecord(i, flag.date(), flag.anomaly());
                }
            }
        }
        Map<String, List<Integer>> ibov = byDate(byAsset.get("ibov"));
        Map<String, List<Integer>> usdbrl = byDate(byAsset.get("usdbrl"));
        List<Summary> complete = new ArrayList<>();
        for (Flag di : byAsset.get("di")) {
            List<Integer> ibovValues = ibov.get(di.date()), usdbrlValues = usdbrl.get(di.date());
            if (ibovValues == null || usdbrlValues == null) continue;
            for (int ibovValue : ibovValues) {
                for (int usdbrlValue : usdbrlValues) {
                    complete.add(new Summary(di.date(), di.anomaly(), ibovValue, usdbrlValue,
                            di.anomaly() + ibovValue + usdbrlValue));
                }
            }
        }
        complete.sort(Comparator.comparing(Summary::date));
        Path output = priceDirectory.resolve("combined_anomalies.csv");
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord("date", "anomaly_di", "anomaly_ibov", "anomaly_usdbrl", "total_anomalies");
            for (Summary row : complete) printer.printRecord(row.date(), row.di(), row.ibov(), row.usdbrl(), row.total());
        }
        return List.copyOf(complete);
    }

    private static Map<String, List<Integer>> byDate(List<Flag> flags) {
        Map<String, List<Integer>> result = new LinkedHashMap<>();
        for (Flag flag : flags) result.computeIfAbsent(flag.date(), ignored -> new ArrayList<>()).add(flag.anomaly());
        return result;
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
