package com.tradeswift.funds;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Registry filtering, liquidation handling, NAV/EWMA and index CSV workflow. */
public final class QuantHedgeFundIndexFiles {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private record InputRow(HedgeFundIndex.NavInput nav, double navReturn) {}
    private record NavKey(String fund, String date, Double quota) {}
    public record Result(int fundRows, int indexRows) {}
    private QuantHedgeFundIndexFiles() {}

    public static Result run(Path registryCsv, Path combinedCsv, Path fundReturnsCsv, Path indexCsv)
            throws IOException {
        Map<String, String> eligible = readEligibleFunds(registryCsv, true);
        List<InputRow> sourceRows = new ArrayList<>();
        Map<String, Double> priorQuota = new HashMap<>();
        try (CSVParser parser = CSVParser.parse(combinedCsv, StandardCharsets.UTF_8, INPUT)) {
            var headers = parser.getHeaderNames();
            int fund = headers.indexOf("CNPJ_FUNDO"), date = headers.indexOf("DT_COMPTC"), quota = headers.indexOf("VL_QUOTA");
            if (fund < 0 || date < 0 || quota < 0)
                throw new IllegalArgumentException("CVM NAV CSV must contain CNPJ_FUNDO, DT_COMPTC, and VL_QUOTA");
            for (var row : parser) {
                String cnpj = blankAsNull(row.get(fund));
                String rawDate = blankAsNull(row.get(date));
                if (cnpj == null || rawDate == null || !eligible.containsKey(cnpj)) continue;
                String liquidation = eligible.get(cnpj);
                if (liquidation != null && normalizeDate(rawDate).compareTo(liquidation) > 0) continue;
                Double value = parseNumber(row.get(quota));
                double navReturn = 0.0;
                Double previous = priorQuota.get(cnpj);
                if (value != null && previous != null && previous != 0) navReturn = value / previous - 1;
                sourceRows.add(new InputRow(new HedgeFundIndex.NavInput(cnpj, rawDate, value), navReturn));
                if (value != null) priorQuota.put(cnpj, value);
            }
        }
        List<HedgeFundIndex.NavInput> nav = sourceRows.stream().map(InputRow::nav).toList();
        var sortedReturns = HedgeFundIndex.calculateEwmaVolatility(nav, 0.94);
        Map<NavKey, ArrayDeque<Double>> navReturns = new HashMap<>();
        for (var row : sourceRows) navReturns.computeIfAbsent(key(row.nav()), ignored -> new ArrayDeque<>()).add(row.navReturn());
        if (fundReturnsCsv.getParent() != null) Files.createDirectories(fundReturnsCsv.getParent());
        try (var writer = Files.newBufferedWriter(fundReturnsCsv, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("CNPJ_FUNDO", "DT_COMPTC", "VL_QUOTA", "NAV_Returns", "EWMA_Volatility")
                     .setRecordSeparator("\n").build())) {
            for (var row : sortedReturns) {
                var values = navReturns.get(key(row.fund(), row.date(), row.quota()));
                double navReturn = values == null || values.isEmpty() ? 0.0 : values.removeFirst();
                printer.printRecord(row.fund(), row.date(), row.quota(), navReturn, row.ewmaVolatility());
            }
        }
        var index = HedgeFundIndex.generateEquityCurve(HedgeFundIndex.createRiskParityIndex(sortedReturns), 100.0);
        if (indexCsv.getParent() != null) Files.createDirectories(indexCsv.getParent());
        try (var writer = Files.newBufferedWriter(indexCsv, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "Returns", "EquityCurve").setRecordSeparator("\n").build())) {
            for (var row : index) printer.printRecord(row.date(), row.returns(), row.equityCurve());
        }
        return new Result(sortedReturns.size(), index.size());
    }

    static Map<String, String> readEligibleFunds(Path path, boolean diOnly) throws IOException {
        Map<String, String> eligible = new HashMap<>();
        try (CSVParser parser = CSVParser.parse(path, StandardCharsets.UTF_8, INPUT)) {
            var h = parser.getHeaderNames();
            int cnpj = h.indexOf("cnpj_fundo_42000"), quant = h.indexOf("flag_fundo_quant_42000");
            int benchmark = h.indexOf("fk_benchmark_43100_42000"), master = h.indexOf("fk_master_referencia_42000_42000");
            int flagship = h.indexOf("flagship_42000"), group = h.indexOf("fk_economic_group_43002_42000");
            int liquidation = h.indexOf("liquidacao_fundo_42000");
            if (cnpj < 0 || quant < 0 || (diOnly && benchmark < 0) || master < 0 || flagship < 0 || group < 0 || liquidation < 0)
                throw new IllegalArgumentException("Funds CSV is missing hedge-fund registry columns");
            for (var row : parser) {
                String id = blankAsNull(row.get(cnpj));
                if (id == null || !isTrue(row.get(quant)) || (diOnly && !isTwo(row.get(benchmark))) || blankAsNull(row.get(master)) != null)
                    continue;
                boolean nonFlagship = isFalse(row.get(flagship)) && blankAsNull(row.get(group)) != null;
                if (nonFlagship) continue;
                String end = blankAsNull(row.get(liquidation));
                eligible.put(id, end == null ? null : normalizeDate(end));
            }
        }
        return eligible;
    }

    private static NavKey key(HedgeFundIndex.NavInput row) { return key(row.fund(), row.date(), row.quota()); }
    private static NavKey key(String fund, String date, Double quota) { return new NavKey(fund, date, quota); }
    private static boolean isTrue(String raw) { return raw.strip().equalsIgnoreCase("true") || raw.strip().equals("1"); }
    private static boolean isFalse(String raw) { return raw.strip().equalsIgnoreCase("false") || raw.strip().equals("0"); }
    private static boolean isTwo(String raw) { try { return Double.parseDouble(raw.strip()) == 2.0; } catch (NumberFormatException e) { return false; } }
    private static String blankAsNull(String raw) {
        String value = raw.strip();
        return value.isEmpty() || value.equalsIgnoreCase("nan") || value.equalsIgnoreCase("na")
                || value.equalsIgnoreCase("null") ? null : value;
    }
    private static Double parseNumber(String raw) {
        if (blankAsNull(raw) == null) return null;
        try { double value = Double.parseDouble(raw.strip()); return Double.isFinite(value) ? value : null; }
        catch (NumberFormatException ignored) { return null; }
    }
    private static String normalizeDate(String raw) {
        try { return LocalDate.parse(raw).toString(); } catch (DateTimeParseException ignored) { }
        try { return OffsetDateTime.parse(raw).toLocalDate().toString(); } catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(raw.replace(' ', 'T')).toLocalDate().toString(); }
        catch (DateTimeParseException error) { throw new IllegalArgumentException("Invalid fund date: " + raw, error); }
    }
}
