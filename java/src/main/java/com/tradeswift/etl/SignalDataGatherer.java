package com.tradeswift.etl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** CSV port of etl.get_or_generate_data.gather_signal_data_x.gather_specific_column_from_csv. */
public final class SignalDataGatherer {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private SignalDataGatherer() {}

    public record Gathered(String asset, Path output, int dates, int signalColumns) {}

    public static List<Gathered> gather(Path inputDirectory, String signalSubstring,
                                        Map<String, Path> outputFiles, List<String> assets,
                                        List<String> keywords) throws IOException {
        List<Path> files;
        try (var paths = Files.list(inputDirectory)) {
            files = paths.filter(path -> path.getFileName().toString().endsWith(".csv"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString())).toList();
        }
        List<Gathered> summaries = new ArrayList<>();
        for (String asset : assets) {
            Path output = outputFiles.get(asset);
            if (output == null) throw new IllegalArgumentException("No output path configured for asset " + asset);
            List<String> assetKeywords = new ArrayList<>(keywords);
            assetKeywords.add(asset + "_");
            TreeMap<String, LinkedHashMap<String, String>> merged = new TreeMap<>();
            List<String> columns = new ArrayList<>();
            for (Path file : files) {
                String filename = file.getFileName().toString();
                if (assetKeywords.stream().noneMatch(filename::contains)) continue;
                try (CSVParser parser = CSVParser.parse(file, StandardCharsets.UTF_8, INPUT)) {
                    Map<String, Integer> headers = parser.getHeaderMap();
                    Integer dateIndex = headers.get("date");
                    if (dateIndex == null) throw new IllegalArgumentException("CSV must contain date: " + file);
                    List<Integer> signalIndices = headers.entrySet().stream()
                            .filter(entry -> entry.getKey().contains(signalSubstring)).map(Map.Entry::getValue).toList();
                    if (signalIndices.size() != 1) throw new IllegalArgumentException("Expected exactly one column containing '" + signalSubstring + "' in " + file);
                    int signalIndex = signalIndices.getFirst();
                    String columnName = filename.substring(0, filename.length() - 4);
                    List<Map.Entry<String, String>> rows = new ArrayList<>();
                    boolean anyNonMissing = false;
                    for (var row : parser) {
                        String date = normalizeDate(row.get(dateIndex));
                        String value = row.get(signalIndex);
                        if (!value.isBlank() && !value.equalsIgnoreCase("nan") && !value.equalsIgnoreCase("na")) anyNonMissing = true;
                        rows.add(Map.entry(date, value));
                    }
                    if (!anyNonMissing) throw new IllegalArgumentException("Signal column contains only missing values in " + file);
                    if (columns.contains(columnName)) throw new IllegalArgumentException("Duplicate signal output column " + columnName);
                    columns.add(columnName);
                    for (var row : rows) {
                        LinkedHashMap<String, String> values = merged.computeIfAbsent(row.getKey(), ignored -> new LinkedHashMap<>());
                        if (values.putIfAbsent(columnName, row.getValue()) != null)
                            throw new IllegalArgumentException("Duplicate date " + row.getKey() + " in " + file);
                    }
                }
            }
            if (columns.isEmpty()) continue;
            if (output.getParent() != null) Files.createDirectories(output.getParent());
            try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
                 CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
                List<String> header = new ArrayList<>(); header.add("date"); header.addAll(columns); printer.printRecord(header);
                for (var row : merged.entrySet()) {
                    List<String> values = new ArrayList<>(); values.add(row.getKey());
                    for (String column : columns) values.add(row.getValue().getOrDefault(column, ""));
                    printer.printRecord(values);
                }
            }
            summaries.add(new Gathered(asset, output, merged.size(), columns.size()));
        }
        return summaries;
    }

    private static String normalizeDate(String raw) {
        String date = raw.strip();
        if (date.length() >= 10 && date.charAt(4) == '-' && date.charAt(7) == '-') return date.substring(0, 10);
        throw new IllegalArgumentException("Expected ISO date in signal CSV: " + raw);
    }
}
