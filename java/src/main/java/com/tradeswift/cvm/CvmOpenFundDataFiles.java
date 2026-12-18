package com.tradeswift.cvm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Local aggregation and combined CSV output from CVM open-fund daily archives. */
public final class CvmOpenFundDataFiles {
    private CvmOpenFundDataFiles() {}
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setDelimiter(';').setHeader()
            .setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    public record Dataset(List<String> columns, List<Map<String, String>> rows) {}

    /** Gathers files whose basename contains any year from 2020 through 2025, as the Python processor does. */
    public static Dataset gather(Path extractDir) throws IOException {
        if (!Files.isDirectory(extractDir)) throw new IOException("CVM extracted-file directory does not exist: " + extractDir);
        List<Path> files;
        try (var stream = Files.list(extractDir)) {
            files = stream.filter(Files::isRegularFile).filter(path -> path.getFileName().toString().endsWith(".csv"))
                    .filter(CvmOpenFundDataFiles::includesSupportedYear).sorted().toList();
        }
        Set<String> columns = new LinkedHashSet<>();
        List<Map<String, String>> rows = new ArrayList<>();
        for (Path file : files) try (CSVParser parser = CSVParser.parse(file, StandardCharsets.ISO_8859_1, INPUT)) {
            columns.addAll(parser.getHeaderMap().keySet());
            for (var record : parser) {
                Map<String, String> row = new LinkedHashMap<>();
                for (String column : parser.getHeaderMap().keySet()) row.put(column, record.get(column));
                rows.add(row);
            }
        }
        List<String> orderedColumns = new ArrayList<>(columns);
        if (!orderedColumns.contains("CNPJ_FUNDO") || !orderedColumns.contains("CNPJ_FUNDO_CLASSE"))
            throw new IOException("CVM open-fund CSVs must contain CNPJ_FUNDO and CNPJ_FUNDO_CLASSE");
        for (Map<String, String> row : rows) {
            if (isMissing(row.get("CNPJ_FUNDO")) && !isMissing(row.get("CNPJ_FUNDO_CLASSE")))
                row.put("CNPJ_FUNDO", row.get("CNPJ_FUNDO_CLASSE"));
        }
        return new Dataset(List.copyOf(orderedColumns), List.copyOf(rows));
    }

    public static void writeCombined(Path destination, Dataset dataset) throws IOException {
        Path parent = destination.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        try (var writer = Files.newBufferedWriter(destination, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setHeader(dataset.columns().toArray(String[]::new)).build())) {
            for (Map<String, String> row : dataset.rows())
                printer.printRecord(dataset.columns().stream().map(column -> {
                    String value = row.get(column);
                    return value == null ? "" : value;
                }).toList());
        }
    }

    private static boolean includesSupportedYear(Path path) {
        String name = path.getFileName().toString();
        for (int year = 2020; year <= 2025; year++) if (name.contains(Integer.toString(year))) return true;
        return false;
    }
    private static boolean isMissing(String value) {
        if (value == null || value.isBlank()) return true;
        return Set.of("nan", "na", "n/a", "null", "none").contains(value.strip().toLowerCase(Locale.ROOT));
    }
}
