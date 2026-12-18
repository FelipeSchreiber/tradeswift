package com.tradeswift.funds;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Monthly category counts and net AUM. Retain closing dates only, never the daily NAV history. */
public final class FundReports {
    private FundReports() {}

    private static final class Closing {
        String date, category;
        boolean inferred, seen;
        Double nav;
    }
    private record Role(String name, boolean feeder) {}
    private static final Role DEFAULT_ROLE = new Role("", false);

    private static Map<String,Map<String,Closing>> closingDates(Path file, boolean types) throws IOException {
        Map<String,Map<String,Closing>> months = new TreeMap<>();
        try (var csv = CSVParser.parse(file, StandardCharsets.UTF_8, FundRoleFiles.FUNDS)) {
            for (var row : csv) {
                String fund = row.get("CNPJ_FUNDO"), date = row.get("DT_COMPTC");
                if (fund.isEmpty()) continue;
                LocalDate.parse(date);
                var closing = months.computeIfAbsent(date.substring(0, 7), unused -> new TreeMap<>())
                        .computeIfAbsent(fund, unused -> new Closing());
                if (closing.date == null || date.compareTo(closing.date) >= 0) {
                    closing.date = date;
                    closing.category = row.get("TP_FUNDO_CORRIGIDO");
                    closing.inferred = types && "preenchido_proximo".equals(row.get("TP_FUNDO_FONTE"));
                }
            }
        }
        return months;
    }

    private static void attachNav(Map<String,Map<String,Closing>> months, Path file) throws IOException {
        try (var csv = CSVParser.parse(file, StandardCharsets.UTF_8, FundRoleFiles.FUNDS)) {
            for (var row : csv) {
                String date = row.get("DT_COMPTC");
                if (date.length() < 7) continue;
                var month = months.get(date.substring(0, 7));
                if (month == null) continue;
                var closing = month.get(row.get("CNPJ_FUNDO"));
                if (closing == null || closing.seen || !date.equals(closing.date)) continue;
                closing.seen = true;
                String text = row.get("VL_PATRIM_LIQ");
                if (text.isBlank() || text.equals("NA")) continue;
                double amount = Double.parseDouble(text);
                if (Double.isFinite(amount)) closing.nav = amount;
            }
        }
    }

    private static LocalDate dateOrNull(String input) {
        try {
            return LocalDate.parse(input);
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    public static List<FundTypeTimeSeries.ClassHistory> loadClasseHistory(Path file) throws IOException {
        var format = FundRoleFiles.FUNDS.builder().setDelimiter(';').build();
        var history = new ArrayList<FundTypeTimeSeries.ClassHistory>();
        try (var csv = CSVParser.parse(file, StandardCharsets.ISO_8859_1, format)) {
            for (var row : csv) {
                LocalDate start = dateOrNull(row.get("DT_INI_CLASSE"));
                if (start == null) continue;
                String category = row.get("CLASSE");
                history.add(new FundTypeTimeSeries.ClassHistory(row.get("CNPJ_FUNDO"),
                        category.isEmpty() ? null : category, start, dateOrNull(row.get("DT_FIM_CLASSE"))));
            }
        }
        history.sort(java.util.Comparator.comparing(FundTypeTimeSeries.ClassHistory::start));
        return history;
    }

    private static Map<String,Role> readRoles(Path file) throws IOException {
        Map<String,Role> roles = new HashMap<>();
        try (var csv = CSVParser.parse(file, StandardCharsets.UTF_8, FundRoleFiles.FUNDS)) {
            for (var row : csv)
                roles.put(row.get("CNPJ_FUNDO"), new Role(row.get("ROLE"), Boolean.parseBoolean(row.get("IS_FEEDER"))));
        }
        return roles;
    }

    private static CSVPrinter output(Path file, String... columns) throws IOException {
        return new CSVPrinter(Files.newBufferedWriter(file), FundRoleFiles.OUTPUT.builder().setHeader(columns).build());
    }

    private static void writeAum(String month, List<FundAumByCategory.AumRow> rows, Map<String,Double> holdings,
                                 CSVPrinter totals, CSVPrinter unclassified) throws IOException {
        var net = FundAumByCategory.splitFeeders(rows, holdings);
        var split = FundAumByCategory.splitFundsOfFunds(net, holdings);
        Map<String,Double> categories = new TreeMap<>();
        boolean valued = false;
        double total = 0, unknown = 0;
        for (var row : split) {
            if (row.aum() == null) continue;
            valued = true;
            total += row.aum();
            if (row.category().equals(FundAumByCategory.UNKNOWN)) unknown += row.aum();
            else categories.merge(row.category(), row.aum(), Double::sum);
        }
        for (var category : categories.entrySet())
            totals.printRecord(month, category.getKey(), category.getValue());
        if (valued) {
            double pct = Math.rint(unknown / total * 100 * 100) / 100;
            String text = Double.isNaN(pct) ? "" : Double.isInfinite(pct) ? (pct > 0 ? "inf" : "-inf") : Double.toString(pct);
            unclassified.printRecord(month, text, unknown, total);
        }
    }

    public static void generate(Path lake, boolean types, boolean aum) throws IOException {
        Path cvm = lake.resolve("cvm"), nav = cvm.resolve("asset_nav_aum"), out = lake.resolve("funds");
        var months = closingDates(nav.resolve("tp_fundo_corrigido.csv"), types);
        var history = loadClasseHistory(cvm.resolve("assets_industry_consolidated/cad_fi_hist_classe.csv"));
        if (aum) attachNav(months, nav.resolve("extracted_files/combined_data.csv"));
        Map<String,Role> roles = aum ? readRoles(out.resolve("role_corrigido.csv")) : Map.of();
        Map<String,Double> holdings = aum ? FundRoleFiles.loadMonthlyCotasTotals(cvm.resolve("cda_cotas_fundos")) : Map.of();
        Files.createDirectories(out);
        try (var counts = types ? output(out.resolve("fund_type_time_series.csv"),
                     "year_month", "CATEGORIA", "is_inferido", "num_fundos") : null;
             var missing = types ? output(out.resolve("fund_type_unknown_pct.csv"),
                     "year_month", "pct_desconhecido", "num_desconhecido", "num_total") : null;
             var totals = aum ? output(out.resolve("aum_by_category.csv"),
                     "year_month", "CATEGORIA", "aum_total") : null;
             var unclassified = aum ? output(out.resolve("aum_unknown_pct.csv"),
                     "year_month", "pct_desconhecido", "aum_desconhecido", "aum_total") : null) {
            for (var entry : months.entrySet()) {
                String month = entry.getKey();
                var closings = entry.getValue();
                List<FundTypeTimeSeries.FundMonth> rows = new ArrayList<>();
                closings.forEach((fund, c) -> rows.add(new FundTypeTimeSeries.FundMonth(
                        fund, month, c.category, c.inferred, Map.of())));
                var resolved = FundTypeTimeSeries.resolveCategories(rows, history);
                if (types) {
                    var summary = FundTypeTimeSeries.buildTimeSeries(resolved);
                    for (var row : summary.counts())
                        counts.printRecord(month, row.category(), row.inferred() ? "True" : "False", row.fundCount());
                    for (var row : summary.unknownPercentage())
                        missing.printRecord(month, row.percentage(), row.unknownCount(), row.totalCount());
                }
                if (aum) {
                    List<FundAumByCategory.AumRow> values = new ArrayList<>();
                    for (var row : resolved) {
                        var role = roles.getOrDefault(row.cnpj(), DEFAULT_ROLE);
                        values.add(new FundAumByCategory.AumRow(row.cnpj(), month, row.category(), role.name(),
                                role.feeder(), closings.get(row.cnpj()).nav));
                    }
                    writeAum(month, values, holdings, totals, unclassified);
                }
            }
        }
    }

    public static void main(String[] args) throws IOException {
        String mode = args.length > 0 ? args[0] : "all";
        if (args.length > 2 || !Set.of("all", "aum", "types").contains(mode))
            throw new IllegalArgumentException("Usage: FundReports [all|types|aum] [lake]");
        String env = System.getenv("TRADESWIFT_DATA_LAKE");
        var lake = Path.of(args.length > 1 ? args[1] : env == null || env.isEmpty() ? "data_lake" : env);
        generate(lake, !mode.equals("aum"), !mode.equals("types"));
    }
}
