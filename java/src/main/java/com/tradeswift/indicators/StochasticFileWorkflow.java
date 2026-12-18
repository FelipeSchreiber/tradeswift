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

/** CSV signal workflow from technicals/stochastic_oscilator.process_price_data. */
public final class StochasticFileWorkflow {
    private StochasticFileWorkflow() {}

    public static int process(Path input, Path output) throws IOException { return process(input, output, 14, 3); }

    public static int process(Path input, Path output, int kWindow, int dWindow) throws IOException {
        List<String> columns = new ArrayList<>();
        List<List<String>> records = new ArrayList<>();
        try (var parser = CSVParser.parse(input, StandardCharsets.UTF_8,
                CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            columns.addAll(parser.getHeaderNames());
            for (String required : List.of("H", "L", "C"))
                if (!columns.contains(required)) throw new IllegalArgumentException("Price CSV must contain " + required + " column: " + input);
            for (var record : parser) {
                List<String> row = new ArrayList<>();
                for (String column : columns) row.add(record.get(column));
                records.add(row);
            }
        }
        double[] high = new double[records.size()], low = new double[records.size()], close = new double[records.size()];
        int hi = columns.indexOf("H"), li = columns.indexOf("L"), ci = columns.indexOf("C");
        for (int i = 0; i < records.size(); i++) {
            high[i] = Double.parseDouble(records.get(i).get(hi));
            low[i] = Double.parseDouble(records.get(i).get(li));
            close[i] = Double.parseDouble(records.get(i).get(ci));
        }
        var result = TechnicalIndicators.stochastic(high, low, close, kWindow, dWindow);
        int[] signals = TechnicalIndicators.stochasticSignals(result.percentK(), result.percentD());
        columns.addAll(List.of("%K", "%d", "stoch_signal", "signal"));
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
            printer.printRecord(columns);
            for (int i = 0; i < records.size(); i++) {
                List<Object> row = new ArrayList<>(records.get(i));
                row.add(result.percentK()[i]); row.add(result.percentD()[i]); row.add(result.stochasticSignal()[i]);
                row.add(i == 0 ? "" : (double) signals[i - 1]);
                for (int j = 0; j < row.size(); j++) if (row.get(j) instanceof Double d && Double.isNaN(d)) row.set(j, "");
                printer.printRecord(row);
            }
        }
        return records.size();
    }
}
