package com.tradeswift.indicators;

import com.tradeswift.math.TechnicalIndicators;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** CSV signal workflow from technicals/bollinger_bands.process_price_data. */
public final class BollingerFileWorkflow {
    private static final List<String> ADDED_COLUMNS = List.of("rolling_mean", "rolling_std", "Middle Banda",
            "Banda Superior", "Banda Inferior", "Banda Superior_0.5", "Banda Inferior_0.5",
            "Banda Superior_1", "Banda Inferior_1", "Banda Superior_1.5", "Banda Inferior_1.5",
            "Banda Superior_2.5", "Banda Inferior_2.5", "diff_mid_to_upp", "diff_current_price_to_mid",
            "bb_signal", "signal");
    private BollingerFileWorkflow() {}
    public static int process(Path input, Path output) throws IOException { return process(input, output, 20, 2); }

    public static int process(Path input, Path output, int window, double numStd) throws IOException {
        List<String> columns = new ArrayList<>(); List<List<String>> records = new ArrayList<>();
        try (var parser = CSVParser.parse(input, StandardCharsets.UTF_8,
                CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            columns.addAll(parser.getHeaderNames());
            if (!columns.contains("C")) throw new IllegalArgumentException("Price CSV must contain C column: " + input);
            for (var record : parser) { List<String> row = new ArrayList<>(); for (String column : columns) row.add(record.get(column)); records.add(row); }
        }
        double[] close = new double[records.size()]; int closeColumn = columns.indexOf("C");
        for (int i = 0; i < close.length; i++) close[i] = Double.parseDouble(records.get(i).get(closeColumn));
        var bb = TechnicalIndicators.bollinger(close, window, numStd);
        int[] signals = TechnicalIndicators.bollingerSignals(close, bb.upper(), bb.lower());
        columns.addAll(ADDED_COLUMNS);
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
            printer.printRecord(columns);
            for (int i = 0; i < records.size(); i++) {
                double mean = bb.middle()[i], upper = bb.upper()[i], lower = bb.lower()[i];
                List<Object> row = new ArrayList<>(records.get(i));
                row.add(mean); row.add(bb.rollingStd()[i]); row.add(mean); row.add(upper); row.add(lower);
                for (double level : new double[]{.5, 1, 1.5, 2.5}) {
                    var band = bb.bands().get(level); row.add(band.upper()[i]); row.add(band.lower()[i]);
                }
                row.add(upper - mean); row.add(close[i] - mean); row.add(bb.bbSignal()[i]);
                row.add(i == 0 ? "" : (double) signals[i - 1]);
                for (int j = 0; j < row.size(); j++) if (row.get(j) instanceof Double d && Double.isNaN(d)) row.set(j, "");
                printer.printRecord(row);
            }
        }
        return records.size();
    }
}
