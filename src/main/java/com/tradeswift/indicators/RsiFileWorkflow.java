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

/** CSV signal workflow from technicals/rsi_signal.process_price_data. */
public final class RsiFileWorkflow {
    private RsiFileWorkflow() {}
    public static int process(Path input, Path output) throws IOException { return process(input, output, 14, 30, 70); }

    public static int process(Path input, Path output, int window, double lowThreshold, double highThreshold) throws IOException {
        List<String> columns = new ArrayList<>(); List<List<String>> records = new ArrayList<>();
        try (var parser = CSVParser.parse(input, StandardCharsets.UTF_8,
                CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            columns.addAll(parser.getHeaderNames());
            if (!columns.contains("C")) throw new IllegalArgumentException("Price CSV must contain C column: " + input);
            for (var record : parser) { List<String> row = new ArrayList<>(); for (String column : columns) row.add(record.get(column)); records.add(row); }
        }
        int closeColumn = columns.indexOf("C"); double[] close = new double[records.size()];
        for (int i = 0; i < close.length; i++) close[i] = Double.parseDouble(records.get(i).get(closeColumn));
        double[] rsi = TechnicalIndicators.rsi(close, window);
        int[] signals = TechnicalIndicators.rsiSignals(rsi, lowThreshold, highThreshold);
        columns.add("RSI_signal"); columns.add("signal");
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
            printer.printRecord(columns);
            for (int i = 0; i < records.size(); i++) {
                List<Object> row = new ArrayList<>(records.get(i)); row.add(Double.isNaN(rsi[i]) ? "" : rsi[i]);
                row.add(i == 0 ? "" : (double) signals[i - 1]); printer.printRecord(row);
            }
        }
        return records.size();
    }
}
