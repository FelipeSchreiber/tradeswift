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

/** CSV portion of technicals/average_convergence_divergence.process_price_data. */
public final class MacdFileWorkflow {
    private static final List<String> OUTPUT_COLUMNS = List.of(
            "eMA_12", "eMA_26", "MAcd_difference", "signal_trend", "MAcd_signal", "signal");
    private MacdFileWorkflow() {}

    public static int process(Path input, Path output) throws IOException { return process(input, output, 12, 26, 9); }

    public static int process(Path input, Path output, int shortWindow, int longWindow, int signalWindow) throws IOException {
        List<String> columns = new ArrayList<>();
        List<List<String>> records = new ArrayList<>();
        try (var parser = CSVParser.parse(input, StandardCharsets.UTF_8,
                CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            columns.addAll(parser.getHeaderNames());
            int closeColumn = columns.indexOf("C");
            if (closeColumn < 0) throw new IllegalArgumentException("Price CSV must contain C column: " + input);
            for (var record : parser) {
                List<String> row = new ArrayList<>();
                for (String column : columns) row.add(record.get(column));
                records.add(row);
            }
        }
        double[] close = new double[records.size()];
        for (int i = 0; i < close.length; i++) close[i] = Double.parseDouble(records.get(i).get(columns.indexOf("C")));
        var macd = TechnicalIndicators.macd(close, shortWindow, longWindow, signalWindow);
        int[] rawSignals = TechnicalIndicators.macdSignals(macd.histogram());
        columns.addAll(OUTPUT_COLUMNS);
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
            printer.printRecord(columns);
            for (int i = 0; i < records.size(); i++) {
                List<Object> row = new ArrayList<>(records.get(i));
                row.add(macd.fastEma()[i]); row.add(macd.slowEma()[i]); row.add(macd.line()[i]);
                row.add(macd.signalLine()[i]); row.add(macd.histogram()[i]);
                row.add(i == 0 ? "" : (double) rawSignals[i - 1]);
                printer.printRecord(row);
            }
        }
        return records.size();
    }
}
