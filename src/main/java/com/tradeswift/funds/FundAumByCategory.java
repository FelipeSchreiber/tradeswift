package com.tradeswift.funds;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** In-memory cores from data/processors/funds/aum_by_category.py. */
public final class FundAumByCategory {
    private FundAumByCategory() {}
    public static final String UNKNOWN = "DESCONHECIDO";
    public static final String FOF_CATEGORY = "FoF (diversificado)";
    private static final String COTAS_PATTERN = "cotas de fundo";

    public record SnapshotInput(String cnpj, LocalDate date, String correctedType) {}
    public record Snapshot(String cnpj, LocalDate date, String yearMonth, String correctedType) {}
    public record NavSnapshot(String cnpj, LocalDate date, String yearMonth, String correctedType, Double aum) {}
    public record CdaPosition(String investor, LocalDate date, String applicationType, Double marketValue) {}
    public record AumRow(String cnpj, String yearMonth, String category, String role, boolean feeder, Double aum) {}

    /** Last report date per fund/month, ordered by closing date and original row order on ties. */
    public static List<Snapshot> closingSnapshots(List<SnapshotInput> rows) {
        Map<String, IndexedSnapshot> last = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            SnapshotInput row = rows.get(i);
            String month = YearMonth.from(row.date()).toString();
            String key = key(row.cnpj(), month);
            var prior = last.get(key);
            if (prior == null || !row.date().isBefore(prior.input().date()))
                last.put(key, new IndexedSnapshot(i, row, month));
        }
        return last.values().stream().sorted(Comparator.comparing((IndexedSnapshot row) -> row.input.date())
                        .thenComparingInt(IndexedSnapshot::index))
                .map(row -> new Snapshot(row.input.cnpj(), row.input.date(), row.month, row.input.correctedType())).toList();
    }

    /** Exact (fund,date) lookup; duplicate source rows keep their first value, like drop_duplicates. */
    public static List<NavSnapshot> attachPatrimony(List<Snapshot> snapshots, List<NavSnapshot> sourceRows) {
        Map<String, Double> values = new LinkedHashMap<>();
        for (NavSnapshot row : sourceRows) {
            String key = key(row.cnpj(), row.date());
            if (!values.containsKey(key)) values.put(key, row.aum());
        }
        List<NavSnapshot> result = new ArrayList<>(snapshots.size());
        for (Snapshot row : snapshots)
            result.add(new NavSnapshot(row.cnpj(), row.date(), row.yearMonth(), row.correctedType(), values.get(key(row.cnpj(), row.date()))));
        return result;
    }

    /** Monthly sum of market value for CDA rows whose TP_APLIC contains 'cotas de fundo'. */
    public static Map<String, Double> monthlyCotasTotals(List<CdaPosition> rows) {
        Map<String, Double> totals = new HashMap<>();
        for (CdaPosition row : rows) {
            if (row.applicationType() == null || !row.applicationType().toLowerCase(Locale.ROOT).contains(COTAS_PATTERN)
                    || row.marketValue() == null || row.marketValue().isNaN()) continue;
            String month = YearMonth.from(row.date()).toString();
            totals.merge(key(row.investor(), month), row.marketValue(), Double::sum);
        }
        return totals;
    }

    /** Removes only the overlapping monthly feeder allocation; keeps its uninvested remainder. */
    public static List<AumRow> splitFeeders(List<AumRow> rows, Map<String, Double> monthlyCotas) {
        List<AumRow> result = new ArrayList<>();
        List<AumRow> feeders = new ArrayList<>();
        for (AumRow row : rows) if (row.feeder()) feeders.add(row); else result.add(row);
        for (AumRow row : feeders) {
            Double amount = clippedMin(row.aum(), monthlyCotas.get(key(row.cnpj(), row.yearMonth())));
            Double remainder = subtractClip(row.aum(), amount);
            if (remainder != null && remainder > 0.0)
                result.add(new AumRow(row.cnpj(), row.yearMonth(), row.category(), row.role(), true, remainder));
        }
        return result;
    }

    /** Splits diversified funds into a FoF slice and the direct-investment remainder. */
    public static List<AumRow> splitFundsOfFunds(List<AumRow> rows, Map<String, Double> monthlyCotas) {
        List<AumRow> result = new ArrayList<>();
        List<AumRow> fof = new ArrayList<>();
        for (AumRow row : rows) if ("Principal (diversificado)".equals(row.role())) fof.add(row); else result.add(row);
        for (AumRow row : fof) {
            Double amount = clippedMin(row.aum(), monthlyCotas.get(key(row.cnpj(), row.yearMonth())));
            Double remainder = subtractClip(row.aum(), amount);
            if (amount != null && amount > 0.0)
                result.add(new AumRow(row.cnpj(), row.yearMonth(), FOF_CATEGORY, row.role(), false, amount));
            if (remainder != null && remainder > 0.0)
                result.add(new AumRow(row.cnpj(), row.yearMonth(), row.category(), row.role(), false, remainder));
        }
        return result;
    }

    private record IndexedSnapshot(int index, SnapshotInput input, String month) {}
    private static String key(String cnpj, LocalDate date) { return cnpj + "\0" + date; }
    static String key(String cnpj, String month) { return cnpj + "\0" + month; }

    // The left join fills absent CDA holdings with zero before the row-wise minimum.
    private static Double clippedMin(Double left, Double right) {
        if (right == null || right.isNaN()) right = 0.0;
        if (left == null || left.isNaN()) return Math.max(0.0, right);
        return Math.max(0.0, Math.min(left, right));
    }
    private static Double subtractClip(Double total, Double amount) {
        if (total == null || total.isNaN() || amount == null || amount.isNaN()) return null;
        return Math.max(0.0, total - amount);
    }
}
