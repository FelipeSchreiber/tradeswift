package com.tradeswift.etl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** File transformation from fomc_and_copom_treatment_file.py. */
public final class PolicySignalFiles {
    private PolicySignalFiles() {}

    public record OutputFiles(Path copom, Path fomc) {}

    public static OutputFiles split(Path inputPath, Path outputDirectory) throws IOException {
        List<String[]> records = new ArrayList<>();
        List<String> columns;
        CSVFormat inputFormat = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
        try (CSVParser parser = CSVParser.parse(inputPath, StandardCharsets.UTF_8, inputFormat)) {
            columns = parser.getHeaderNames();
            int dateColumn = columns.indexOf("date");
            int copomColumn = columns.indexOf("copom");
            int fomcColumn = columns.indexOf("fomc");
            if (dateColumn < 0 || copomColumn < 0 || fomcColumn < 0)
                throw new IllegalArgumentException("Input CSV must contain date, copom, and fomc columns");
            for (var row : parser) {
                String[] values = new String[]{row.get(dateColumn), row.get(copomColumn), row.get(fomcColumn)};
                records.add(values);
            }
        }
        Files.createDirectories(outputDirectory);
        Path copomPath = outputDirectory.resolve("copom_data.csv");
        Path fomcPath = outputDirectory.resolve("fomc_data.csv");
        write(copomPath, records, 1);
        write(fomcPath, records, 2);
        return new OutputFiles(copomPath, fomcPath);
    }

    private static void write(Path path, List<String[]> rows, int valueColumn) throws IOException {
        try (var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "signal").setRecordSeparator("\n").build())) {
            for (String[] row : rows) printer.printRecord(row[0], row[valueColumn]);
        }
    }
}
