package com.tradeswift.funds;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

/** Daily active-fund counts from the CVM consolidated registry. */
public final class FundIndustryTimeSeries {
    private FundIndustryTimeSeries() {}
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder().setDelimiter(';').setHeader()
            .setSkipHeaderRecord(true).setIgnoreEmptyLines(true).setIgnoreSurroundingSpaces(true).build();
    public record Point(LocalDate date, long activeFunds) {}

    public static List<Point> build(Path registry) throws IOException {
        Map<String,Integer> columns = new LinkedHashMap<>(); List<Range> ranges = new ArrayList<>();
        LocalDate firstRegistration = null, lastCancellation = null;
        try (CSVParser parser = CSVParser.parse(registry, StandardCharsets.ISO_8859_1, INPUT)) {
            parser.getHeaderMap().forEach(columns::put);
            if (!columns.containsKey("Data_Registro") || !columns.containsKey("Data_Cancelamento"))
                throw new IOException("Required fund registry columns missing: Data_Registro, Data_Cancelamento");
            for (var row : parser) {
                LocalDate start = parseDate(row.get("Data_Registro"));
                LocalDate end = parseDate(row.get("Data_Cancelamento"));
                if (start != null && (firstRegistration == null || start.isBefore(firstRegistration))) firstRegistration = start;
                if (end != null && (lastCancellation == null || end.isAfter(lastCancellation))) lastCancellation = end;
                if (start != null && (end == null || end.isAfter(start))) ranges.add(new Range(start, end));
            }
        }
        if (firstRegistration == null || lastCancellation == null || lastCancellation.isBefore(firstRegistration)) return List.of();
        TreeMap<LocalDate,Long> events = new TreeMap<>();
        for (Range range : ranges) {
            events.merge(range.start(), 1L, Long::sum);
            if (range.end() != null) events.merge(range.end(), -1L, Long::sum);
        }
        List<Point> result = new ArrayList<>(); long active = 0;
        for (LocalDate date = firstRegistration; !date.isAfter(lastCancellation); date = date.plusDays(1)) {
            active += events.getOrDefault(date, 0L);
            result.add(new Point(date, active));
        }
        return List.copyOf(result);
    }

    public static boolean modifiedToday(Path path) throws IOException {
        return Files.exists(path) && Files.getLastModifiedTime(path).toInstant()
                .atZone(ZoneId.systemDefault()).toLocalDate().equals(LocalDate.now());
    }

    /** Rebuilds only when the existing output was not modified today, like the Python job. */
    public static boolean updateIfStale(Path registry, Path output) throws IOException {
        if (modifiedToday(output)) return false;
        List<Point> points = build(registry); Files.createDirectories(output.toAbsolutePath().getParent());
        StringBuilder csv = new StringBuilder(",0\n");
        for (Point point : points) csv.append(point.date()).append(',').append(point.activeFunds()).append('\n');
        Files.writeString(output, csv, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        return true;
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 2) throw new IllegalArgumentException("Usage: [registry.csv] [time_series.csv]");
        String lake = System.getenv().getOrDefault("TRADESWIFT_DATA_LAKE", "data_lake");
        Path dir = Path.of(lake, "cvm", "assets_industry_consolidated");
        Path input = args.length > 0 ? Path.of(args[0]) : dir.resolve("registro_fundo.csv");
        Path output = args.length > 1 ? Path.of(args[1]) : dir.resolve("time_series.csv");
        if (!updateIfStale(input, output)) System.out.println("time_series.csv atualizado hoje; mantendo arquivo existente.");
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("nan")) return null;
        String text = value.strip();
        for (DateTimeFormatter formatter : List.of(DateTimeFormatter.ISO_LOCAL_DATE,
                DateTimeFormatter.ofPattern("dd/MM/uuuu"), DateTimeFormatter.ofPattern("uuuuMMdd"))) {
            try { return LocalDate.parse(text, formatter); } catch (DateTimeParseException ignored) { }
        }
        try { return LocalDateTime.parse(text).toLocalDate(); } catch (DateTimeParseException ignored) { return null; }
    }
    private record Range(LocalDate start, LocalDate end) {}
}
