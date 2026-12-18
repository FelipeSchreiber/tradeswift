package com.tradeswift.cvm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Incremental CVM daily-informe collector and append/truncate file workflow. */
public final class CvmDailyInformeCollector {
    private static final URI MONTHLY_BASE = URI.create("https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/");
    private static final URI HISTORY_BASE = URI.create("https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/HIST/");
    private static final String COMBINED = "combined_data.csv";
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    private static final CSVFormat UTF8_INPUT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private static final CSVFormat LATIN1_SEMICOLON = CSVFormat.DEFAULT.builder().setDelimiter(';').setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    public record RunResult(LocalDate since, int downloads, long appendedRows, long keptRows, long droppedRows) {}
    private record Archive(URI uri, String filename) {}
    private CvmDailyInformeCollector() {}

    public static RunResult run(Path extractDirectory, boolean full, LocalDate truncateAfter, HttpClient client)
            throws IOException, InterruptedException {
        Files.createDirectories(extractDirectory);
        Path combined = extractDirectory.resolve(COMBINED);
        if (truncateAfter != null) {
            long[] counts = truncateAfter(combined, truncateAfter);
            return new RunResult(null, 0, 0, counts[0], counts[1]);
        }
        LocalDate since = full ? null : lastDate(combined);
        int downloaded = 0;
        for (Archive archive : plan(since, LocalDate.now(), full)) {
            if (CvmFundRegistryCollector.downloadAll(archive.uri(), extractDirectory, client)) downloaded++;
            else System.err.println("WARN: CVM archive unavailable: " + archive.filename());
        }
        long appended = appendExtractedCsvs(extractDirectory, combined, since);
        return new RunResult(since, downloaded, appended, 0, 0);
    }

    static List<Archive> plan(LocalDate since, LocalDate today, boolean forceFull) {
        List<Archive> result = new ArrayList<>();
        if (forceFull || since == null) {
            for (int year = 2000; year <= 2020; year++) {
                String name = "inf_diario_fi_" + year + ".zip";
                result.add(new Archive(HISTORY_BASE.resolve(name), name));
            }
            addMonths(result, YearMonth.of(2021, 1), YearMonth.from(today));
        } else {
            addMonths(result, YearMonth.from(since), YearMonth.from(today));
        }
        return result;
    }

    private static void addMonths(List<Archive> out, YearMonth first, YearMonth last) {
        for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
            String name = "inf_diario_fi_%04d%02d.zip".formatted(month.getYear(), month.getMonthValue());
            out.add(new Archive(MONTHLY_BASE.resolve(name), name));
        }
    }

    static LocalDate lastDate(Path combined) throws IOException {
        if (!Files.exists(combined)) return null;
        LocalDate max = null;
        try (CSVParser parser = CSVParser.parse(combined, StandardCharsets.UTF_8, UTF8_INPUT)) {
            int date = parser.getHeaderNames().indexOf("DT_COMPTC");
            if (date < 0) throw new IllegalArgumentException("Combined CVM CSV is missing DT_COMPTC");
            for (var row : parser) {
                LocalDate parsed = parseDateOrNull(row.get(date));
                if (parsed != null && (max == null || parsed.isAfter(max))) max = parsed;
            }
        }
        return max;
    }

    static long[] truncateAfter(Path combined, LocalDate cutoff) throws IOException {
        if (!Files.exists(combined)) return new long[]{0, 0};
        Path temporary = combined.resolveSibling(combined.getFileName() + ".tmp");
        long kept = 0, dropped = 0;
        try (CSVParser parser = CSVParser.parse(combined, StandardCharsets.UTF_8, UTF8_INPUT);
             var writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader(parser.getHeaderNames().toArray(String[]::new)).setRecordSeparator("\n").build())) {
            int date = parser.getHeaderNames().indexOf("DT_COMPTC");
            if (date < 0) throw new IllegalArgumentException("Combined CVM CSV is missing DT_COMPTC");
            for (var row : parser) {
                LocalDate parsed = parseDateOrNull(row.get(date));
                if (parsed != null && parsed.isAfter(cutoff)) { dropped++; continue; }
                printer.printRecord(row);
                kept++;
            }
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(temporary);
            throw failure;
        }
        moveReplace(temporary, combined);
        return new long[]{kept, dropped};
    }

    static long appendExtractedCsvs(Path directory, Path combined, LocalDate since) throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.csv")) {
            for (Path file : stream) if (!file.getFileName().toString().equals(COMBINED) && Files.isRegularFile(file)) files.add(file);
        }
        long written = 0;
        if (!files.isEmpty()) {
            List<String> outputColumns = Files.exists(combined) ? readHeader(combined, UTF8_INPUT, StandardCharsets.UTF_8)
                    : unionHeaders(files);
            boolean existing = Files.exists(combined);
            try (var writer = Files.newBufferedWriter(combined, StandardCharsets.UTF_8,
                         java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                 var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
                if (!existing) printer.printRecord(outputColumns);
                for (Path file : files) written += appendFile(file, outputColumns, since, printer);
            }
        }
        // The source workflow removes extracted archives and intermediate files after appending.
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path file : stream)
                if (Files.isRegularFile(file) && !file.equals(combined)) Files.deleteIfExists(file);
        }
        return written;
    }

    private static long appendFile(Path file, List<String> outputColumns, LocalDate since, CSVPrinter printer) throws IOException {
        long count = 0;
        try (CSVParser parser = CSVParser.parse(file, LATIN1, LATIN1_SEMICOLON)) {
            List<String> headers = normalizeHeaders(parser.getHeaderNames());
            Map<String, Integer> indices = new LinkedHashMap<>();
            for (int i = 0; i < headers.size(); i++) indices.putIfAbsent(headers.get(i), i);
            int dateIndex = indices.getOrDefault("DT_COMPTC", -1);
            for (var row : parser) {
                if (since != null && dateIndex >= 0) {
                    LocalDate parsed = parseDateOrNull(row.get(dateIndex));
                    if (parsed == null || !parsed.isAfter(since)) continue;
                }
                List<String> values = new ArrayList<>(outputColumns.size());
                for (String name : outputColumns) {
                    Integer index = indices.get(name);
                    values.add(index == null || index >= row.size() ? "" : row.get(index));
                }
                printer.printRecord(values);
                count++;
            }
        }
        return count;
    }

    private static List<String> unionHeaders(List<Path> files) throws IOException {
        LinkedHashMap<String, Boolean> columns = new LinkedHashMap<>();
        for (Path file : files) for (String name : normalizeHeaders(readHeader(file, LATIN1_SEMICOLON, LATIN1))) columns.putIfAbsent(name, true);
        return List.copyOf(columns.keySet());
    }

    private static List<String> readHeader(Path file, CSVFormat format, Charset charset) throws IOException {
        try (CSVParser parser = CSVParser.parse(file, charset, format)) { return parser.getHeaderNames(); }
    }

    private static List<String> normalizeHeaders(List<String> names) {
        List<String> output = new ArrayList<>(names.size());
        for (String name : names) {
            if (name.equals("TP_FUNDO_CLASSE")) output.add("TP_FUNDO");
            else if (name.equals("CNPJ_FUNDO_CLASSE")) output.add("CNPJ_FUNDO");
            else output.add(name);
        }
        return output;
    }

    private static LocalDate parseDateOrNull(String raw) {
        String value = raw.strip();
        if (value.isEmpty() || value.equalsIgnoreCase("nan") || value.equalsIgnoreCase("na")) return null;
        try { return LocalDate.parse(value); } catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(value.replace(' ', 'T')).toLocalDate(); } catch (DateTimeParseException ignored) { }
        return null;
    }

    private static void moveReplace(Path source, Path target) throws IOException {
        try { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING); }
    }
}
