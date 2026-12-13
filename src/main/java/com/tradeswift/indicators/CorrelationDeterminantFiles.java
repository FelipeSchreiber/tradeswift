package com.tradeswift.indicators;

import com.tradeswift.math.AnomalyMeasures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** File workflow from determinant_deprecated.py, preserving pandas inner-merge expansion. */
public final class CorrelationDeterminantFiles {
    private CorrelationDeterminantFiles() {}

    public record Correlation(String date, Double value) {}
    public record Row(String date, double diIbov, double diUsdbrl, double ibovUsdbrl, Double determinant) {}

    public static List<Row> run(Path inputDirectory, Path outputCsv, int windowSize) throws IOException {
        if (windowSize < 1) throw new IllegalArgumentException("window_size must be positive");
        List<Correlation> diIbov = read(inputDirectory.resolve("di_ibov_ewma_corr.csv"));
        List<Correlation> diUsdbrl = read(inputDirectory.resolve("di_usdbrl_ewma_corr.csv"));
        List<Correlation> ibovUsdbrl = read(inputDirectory.resolve("ibov_usdbrl_ewma_corr.csv"));
        List<Row> rows = new ArrayList<>();
        // pandas merge is an inner join and expands duplicate keys as a Cartesian product.
        for (Correlation left : diIbov) for (Correlation middle : diUsdbrl) {
            if (!left.date().equals(middle.date())) continue;
            for (Correlation right : ibovUsdbrl) {
                if (!left.date().equals(right.date())) continue;
                int i = rows.size();
                Double determinant = i < windowSize - 1 ? null
                        : AnomalyMeasures.determinant(new double[][] {
                            {1.0, left.value(), middle.value()},
                            {left.value(), 1.0, right.value()},
                            {middle.value(), right.value(), 1.0}
                        });
                rows.add(new Row(left.date(), left.value(), middle.value(), right.value(), determinant));
            }
        }
        if (outputCsv.getParent() != null) Files.createDirectories(outputCsv.getParent());
        try (var writer = Files.newBufferedWriter(outputCsv, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())) {
            printer.printRecord("date", "di_ibov", "di_usdbrl", "ibov_usdbrl", "Rolling_Determinant");
            for (Row row : rows) printer.printRecord(row.date(), row.diIbov(), row.diUsdbrl(), row.ibovUsdbrl(),
                    row.determinant() == null || Double.isNaN(row.determinant()) ? "" : row.determinant());
        }
        return rows;
    }

    private static List<Correlation> read(Path path) throws IOException {
        List<Correlation> result = new ArrayList<>();
        try (var parser = CSVParser.parse(path, StandardCharsets.UTF_8,
                CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            if (!parser.getHeaderMap().containsKey("date") || !parser.getHeaderMap().containsKey("Correlation"))
                throw new IllegalArgumentException("Correlation CSV must contain date and Correlation columns: " + path);
            for (var record : parser) {
                String date = normalizeDate(record.get("date"));
                String raw = record.get("Correlation").strip();
                Double value = raw.isEmpty() || raw.equalsIgnoreCase("nan") ? Double.NaN : Double.valueOf(raw);
                result.add(new Correlation(date, value));
            }
        }
        return result;
    }

    private static String normalizeDate(String raw) {
        String value = raw.strip();
        try { return LocalDate.parse(value).toString(); } catch (DateTimeParseException ignored) { }
        try { return OffsetDateTime.parse(value).toLocalDate().toString(); } catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(value.replace(' ', 'T')).toLocalDate().toString(); }
        catch (DateTimeParseException error) { throw new IllegalArgumentException("Invalid correlation date: " + value, error); }
    }
}
