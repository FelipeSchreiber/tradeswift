package com.tradeswift.etl;

import com.tradeswift.math.TechnicalIndicators;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** CSV workflow from generate_below_and_above_hedge_fund_index.py. */
public final class HedgeFundIndexSignalFiles {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private record Row(String date, Double returns, Double equity, Double cdi, double signal) {}
    private HedgeFundIndexSignalFiles() {}

    public static int run(Path cdiCsv, Path indexCsv, Path rawOutput, Path smoothedOutput, int window)
            throws IOException {
        if (window < 1) throw new IllegalArgumentException("window must be positive");
        Map<String, List<Double>> cdiByDate = new HashMap<>();
        try (CSVParser parser = CSVParser.parse(cdiCsv, StandardCharsets.UTF_8, INPUT)) {
            var headers = parser.getHeaderNames();
            int date = headers.indexOf("date"), signal = headers.indexOf("signal");
            if (date < 0 || signal < 0) throw new IllegalArgumentException("CDI CSV must contain date and signal columns");
            for (var row : parser) cdiByDate.computeIfAbsent(row.get(date), ignored -> new ArrayList<>())
                    .add(parseNumber(row.get(signal)));
        }
        List<Row> rows = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(indexCsv, StandardCharsets.UTF_8, INPUT)) {
            var headers = parser.getHeaderNames();
            int date = headers.indexOf("date"), returns = headers.indexOf("Returns"), equity = headers.indexOf("EquityCurve");
            if (date < 0 || returns < 0 || equity < 0)
                throw new IllegalArgumentException("Index CSV must contain date, Returns, and EquityCurve columns");
            for (var row : parser) {
                List<Double> cdiValues = cdiByDate.get(row.get(date));
                if (cdiValues == null) continue;
                Double rawReturns = parseNumber(row.get(returns));
                Double scaledReturns = rawReturns == null ? null : rawReturns * 100.0;
                Double rawEquity = parseNumber(row.get(equity));
                for (Double cdi : cdiValues) {
                    // pandas' comparison with NaN is false, so missing inputs yield +1.
                    double value = cdi != null && scaledReturns != null && cdi > scaledReturns ? -1 : 1;
                    rows.add(new Row(row.get(date), scaledReturns, rawEquity, cdi, value));
                }
            }
        }
        double[] signals = rows.stream().mapToDouble(Row::signal).toArray();
        double[] modes = TechnicalIndicators.movingMode(signals, window);
        writeRaw(rawOutput, rows);
        writeSmoothed(smoothedOutput, rows, modes);
        return rows.size();
    }

    private static Double parseNumber(String raw) {
        String value = raw.strip();
        if (value.isEmpty() || value.equalsIgnoreCase("nan") || value.equalsIgnoreCase("na")) return null;
        try { return Double.parseDouble(value); }
        catch (NumberFormatException error) { throw new IllegalArgumentException("Invalid numeric CSV value: " + raw, error); }
    }

    private static void writeRaw(Path path, List<Row> rows) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "Returns", "EquityCurve", "cdi_diario", "signal")
                     .setRecordSeparator("\n").build())) {
            for (Row row : rows) printer.printRecord(row.date(), row.returns(), row.equity(), row.cdi(), row.signal());
        }
    }

    private static void writeSmoothed(Path path, List<Row> rows, double[] modes) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "Returns", "EquityCurve", "signal")
                     .setRecordSeparator("\n").build())) {
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                printer.printRecord(row.date(), row.returns(), row.equity(),
                        Double.isFinite(modes[i]) ? modes[i] : null);
            }
        }
    }
}
