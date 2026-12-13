package com.tradeswift.cvm;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** In-memory builder for the tidy output of balance_sheet_timeseries.py. */
public final class BalanceSheetProcessor {
    private BalanceSheetProcessor() {}
    private static final Set<String> LEVEL3_ACCOUNTS = Set.of("1.01.01", "1.01.02", "2.01.04", "2.02.01");

    public record Input(String cnpj, LocalDate referDate, String version, String companyName, String cvmCode,
                        String currencyScale, String order, LocalDate endDate, String accountCode,
                        String accountDescription, String value, String standardized, String side, String scope) {}
    public record Row(String cnpj, String cvmCode, String companyName, String scope, String side,
                      LocalDate endDate, String quarter, String accountCode, String accountDescription,
                      int level, boolean equity, double value) {}
    public record Company(String cvmCode, String cnpj, String companyName, int periodCount,
                          LocalDate firstPeriod, LocalDate lastPeriod, String scopes) {}

    public static List<Row> build(List<Input> input) {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) {
            Input row = input.get(i);
            if (row.order() != null && row.order().toUpperCase(java.util.Locale.ROOT).startsWith("PEN")) continue;
            if (!"S".equals(row.standardized() == null ? "NAN" : row.standardized().toUpperCase(java.util.Locale.ROOT))) continue;
            int level = (int) row.accountCode().chars().filter(ch -> ch == '.').count() + 1;
            if (level > 2 && !LEVEL3_ACCOUNTS.contains(row.accountCode())) continue;
            Double amount = CvmFinancialUtils.toReais(row.value(), row.currencyScale());
            if (amount == null || amount.isNaN() || row.endDate() == null) continue;
            candidates.add(new Candidate(i, row, level, amount));
        }
        candidates.sort(Comparator.comparing((Candidate row) -> row.input.referDate(),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(row -> version(row.input.version())));
        Map<BalanceKey, Integer> latest = new HashMap<>();
        for (int i = 0; i < candidates.size(); i++) {
            Input row = candidates.get(i).input;
            latest.put(new BalanceKey(row.cvmCode(), row.scope(), row.side(), row.endDate(), row.accountCode()), i);
        }
        List<Row> output = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            Input row = candidate.input;
            if (!Integer.valueOf(i).equals(latest.get(new BalanceKey(row.cvmCode(), row.scope(), row.side(), row.endDate(), row.accountCode())))) continue;
            output.add(new Row(row.cnpj(), row.cvmCode().strip(), row.companyName().strip(), row.scope(), row.side(),
                    row.endDate(), CvmFinancialUtils.quarterLabel(row.endDate().getYear(), row.endDate().getMonthValue()),
                    row.accountCode(), row.accountDescription().strip(), candidate.level,
                    CvmFinancialUtils.isEquityDescription(row.accountDescription()), candidate.amount));
        }
        output.sort(Comparator.comparing(Row::companyName).thenComparing(Row::scope).thenComparing(Row::side)
                .thenComparing(Row::endDate).thenComparing(Row::accountCode));
        return output;
    }

    public static List<Company> companiesIndex(List<Row> timeSeries) {
        Map<String, List<Row>> groups = new HashMap<>();
        for (Row row : timeSeries) groups.computeIfAbsent(row.cvmCode(), ignored -> new ArrayList<>()).add(row);
        List<Company> result = new ArrayList<>();
        for (var entry : groups.entrySet()) {
            List<Row> rows = entry.getValue();
            Set<LocalDate> dates = new HashSet<>(); Set<String> scopes = new java.util.TreeSet<>();
            LocalDate first = null, last = null;
            for (Row row : rows) {
                dates.add(row.endDate()); scopes.add(row.scope());
                if (first == null || row.endDate().isBefore(first)) first = row.endDate();
                if (last == null || row.endDate().isAfter(last)) last = row.endDate();
            }
            Row sample = rows.get(0);
            result.add(new Company(entry.getKey(), sample.cnpj(), sample.companyName(), dates.size(), first, last,
                    String.join(",", scopes)));
        }
        result.sort(Comparator.comparing(Company::companyName));
        return result;
    }

    private record Candidate(int originalIndex, Input input, int level, double amount) {}
    private record BalanceKey(String cvmCode, String scope, String side, LocalDate endDate, String accountCode) {}
    private static double version(String value) {
        try { return value == null ? 1.0 : Double.parseDouble(value.strip()); }
        catch (NumberFormatException ignored) { return 1.0; }
    }
}
