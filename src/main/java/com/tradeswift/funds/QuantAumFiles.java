package com.tradeswift.funds;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Streaming CSV adapter for etl/get_or_generate_data/quant_aum/quant_aum.py. */
public final class QuantAumFiles {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private static final ObjectMapper JSON = new ObjectMapper();
    private record Key(String date, String cnpj) {}
    public record AumPoint(String date, double totalAum) {}
    private QuantAumFiles() {}

    public static List<AumPoint> run(Path fundsCsv, Path combinedCsv, Path outputCsv, Path outputJson)
            throws IOException {
        Set<String> cnpjs = getQuantCnpjs(fundsCsv);
        // Like pandas drop_duplicates(keep="last"), later duplicate CVM rows replace earlier ones.
        Map<Key, Double> latestByDateAndCnpj = new LinkedHashMap<>();
        try (CSVParser parser = CSVParser.parse(combinedCsv, StandardCharsets.UTF_8, INPUT)) {
            var headers = parser.getHeaderNames();
            int date = headers.indexOf("DT_COMPTC"), oldCnpj = headers.indexOf("CNPJ_FUNDO");
            int classCnpj = headers.indexOf("CNPJ_FUNDO_CLASSE"), aum = headers.indexOf("VL_PATRIM_LIQ");
            if (date < 0 || oldCnpj < 0 || classCnpj < 0 || aum < 0)
                throw new IllegalArgumentException("CVM CSV must contain DT_COMPTC, CNPJ_FUNDO, CNPJ_FUNDO_CLASSE, and VL_PATRIM_LIQ");
            for (var row : parser) {
                String cnpj = blankAsNull(row.get(oldCnpj));
                if (cnpj == null) cnpj = blankAsNull(row.get(classCnpj));
                if (cnpj == null || !cnpjs.contains(cnpj)) continue;
                String rawDate = blankAsNull(row.get(date));
                Double value = parseNumber(row.get(aum));
                if (rawDate == null || value == null) continue;
                latestByDateAndCnpj.put(new Key(rawDate, cnpj), value);
            }
        }
        if (latestByDateAndCnpj.isEmpty())
            throw new IllegalStateException("No matching rows for quant CNPJs in combined_data.csv");

        Map<String, Double> sumByDate = new HashMap<>();
        for (var entry : latestByDateAndCnpj.entrySet())
            sumByDate.merge(normalizeDate(entry.getKey().date()), entry.getValue(), Double::sum);
        TreeMap<String, Double> sorted = new TreeMap<>(sumByDate);
        List<AumPoint> points = new ArrayList<>(sorted.size());
        sorted.forEach((date, value) -> points.add(new AumPoint(date, value)));
        writeCsv(points, outputCsv);
        writeJson(points, outputJson);
        return points;
    }

    private static Set<String> getQuantCnpjs(Path fundsCsv) throws IOException {
        Set<String> result = new HashSet<>();
        try (CSVParser parser = CSVParser.parse(fundsCsv, StandardCharsets.UTF_8, INPUT)) {
            var headers = parser.getHeaderNames();
            int flag = headers.indexOf("flag_fundo_quant_42000");
            int cnpj = headers.indexOf("cnpj_fundo_42000");
            if (flag < 0 || cnpj < 0)
                throw new IllegalArgumentException("Funds CSV must contain flag_fundo_quant_42000 and cnpj_fundo_42000");
            for (var row : parser) {
                String enabled = row.get(flag).strip();
                String id = blankAsNull(row.get(cnpj));
                if (id != null && (enabled.equalsIgnoreCase("true") || enabled.equals("1"))) result.add(id);
            }
        }
        return result;
    }

    private static String blankAsNull(String value) {
        String trimmed = value.strip();
        return trimmed.isEmpty() || trimmed.equalsIgnoreCase("nan") || trimmed.equalsIgnoreCase("na")
                || trimmed.equalsIgnoreCase("null") ? null : trimmed;
    }

    private static Double parseNumber(String raw) {
        String value = raw.strip();
        if (blankAsNull(value) == null) return null;
        try {
            double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException ignored) { return null; }
    }

    private static String normalizeDate(String value) {
        try { return LocalDate.parse(value).toString(); }
        catch (DateTimeParseException ignored) { }
        try { return OffsetDateTime.parse(value).toLocalDate().toString(); }
        catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(value.replace(' ', 'T')).toLocalDate().toString(); }
        catch (DateTimeParseException error) { throw new IllegalArgumentException("Invalid CVM date: " + value, error); }
    }

    private static void writeCsv(List<AumPoint> points, Path path) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "total_aum").setRecordSeparator("\n").build())) {
            for (var point : points) printer.printRecord(point.date(), point.totalAum());
        }
    }

    private static void writeJson(List<AumPoint> points, Path path) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        var values = points.stream().map(point -> Map.of("date", point.date(), "total_aum", point.totalAum())).toList();
        JSON.writeValue(path.toFile(), values);
    }
}
