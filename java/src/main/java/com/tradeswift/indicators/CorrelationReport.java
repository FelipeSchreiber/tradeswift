package com.tradeswift.indicators;

import com.tradeswift.math.AnomalyMeasures;
import com.tradeswift.math.TechnicalIndicators;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Three-asset EWMA and anomaly exports from signals_others/correlation.py. */
public final class CorrelationReport {
    private CorrelationReport() {}
    private static final List<String> ASSETS = List.of("di", "ibov", "usdbrl");

    private static void load(TreeMap<LocalDate,List<List<Double>>> prices, Path file, int asset) throws IOException {
        var format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
        try (var csv = CSVParser.parse(file, StandardCharsets.UTF_8, format)) {
            if (!csv.getHeaderNames().containsAll(List.of("date", "C")))
                throw new IllegalArgumentException("missing date or C in " + file);
            for (var row : csv) {
                LocalDate date = LocalDate.parse(row.get("date"));
                String text = row.get("C");
                double price = Double.NaN;
                if (!text.isEmpty() && !text.equals("NaN")) {
                    price = Double.parseDouble(text);
                    if (!Double.isFinite(price) || price <= 0) throw new IllegalArgumentException("invalid close " + text);
                }
                prices.computeIfAbsent(date, d -> List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>()))
                        .get(asset).add(price);
            }
        }
    }

    private static CSVPrinter output(Path file, String... header) throws IOException {
        var format = CSVFormat.DEFAULT.builder().setHeader(header).setRecordSeparator("\n").build();
        return new CSVPrinter(Files.newBufferedWriter(file), format);
    }

    private static String number(double value) {
        return Double.isFinite(value) ? Double.toString(value) : "";
    }

    public static void generate(Path input, Path out) throws IOException {
        var prices = new TreeMap<LocalDate,List<List<Double>>>();
        Path[] paths = new Path[3];
        for (int i = 0; i < 3; ++i) {
            paths[i] = input.resolve("price_data_" + ASSETS.get(i) + ".csv");
            load(prices, paths[i], i);
        }
        // Keep all outer-join rows for percent changes, then mask missing closes.
        List<LocalDate> dates = new ArrayList<>();
        List<double[]> returns = new ArrayList<>();
        double[] previous = {Double.NaN, Double.NaN, Double.NaN};
        for (var entry : prices.entrySet()) {
            var day = entry.getValue();
            for (var series : day) if (series.isEmpty()) series.add(Double.NaN);
            for (double a : day.get(0)) for (double b : day.get(1)) for (double c : day.get(2)) {
                double[] row = {a,b,c};
                for (int i = 0; i < 3; ++i) if (Double.isFinite(row[i])) {
                    double price = row[i];
                    row[i] = price / previous[i] - 1;
                    previous[i] = price;
                }
                if (Arrays.stream(row).allMatch(Double::isFinite)) {
                    dates.add(entry.getKey());
                    returns.add(row);
                }
            }
        }
        var covariance = TechnicalIndicators.ewmaCovarianceSequence(returns.toArray(double[][]::new), .94);
        var correlations = new TreeMap<LocalDate,double[][]>();
        for (int i = 0; i < dates.size(); ++i)
            correlations.put(dates.get(i), TechnicalIndicators.covarianceToCorrelation(covariance[i]));
        Path measures = Files.createDirectories(out.resolve("market_anomaly_measures"));
        for (int i = 0; i < 3; ++i) for (int j = i + 1; j < 3; ++j) {
            String a = ASSETS.get(i), b = ASSETS.get(j);
            Path signal = out.resolve("signal_data").resolve(a + "_" + b + "_ewma_corr.csv");
            EwmaCorrelationFileWorkflow.process(paths[i], paths[j], signal, 33);
            try (var pair = output(measures.resolve("correlation_" + a + ".C_" + b + ".C.csv"), "date", "correlation")) {
                for (var row : correlations.entrySet())
                    pair.printRecord(row.getKey(), number(row.getValue()[i][j]));
            }
        }
        try (var det = output(measures.resolve("brasil_determinant.csv"), "date", "determinant")) {
            for (var row : correlations.entrySet())
                det.printRecord(row.getKey(), number(AnomalyMeasures.determinant(row.getValue())));
        }
        try (var distances = output(measures.resolve("mahalanobis.csv"), "date", "mahalanobis", "moving_average")) {
            double[] values = new double[dates.size()];
            for (int i = 4; i < dates.size(); ++i) {
                values[i] = Math.sqrt(AnomalyMeasures.mahalanobisFromZero(returns.get(i), correlations.get(dates.get(i))));
                double mean = i < 24 ? Double.NaN : Arrays.stream(values, i - 20, i + 1).average().orElseThrow();
                distances.printRecord(dates.get(i), number(values[i]), number(mean));
            }
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("Usage: CorrelationReport <price_dir> <output_dir>");
        generate(Path.of(args[0]), Path.of(args[1]));
    }
}
