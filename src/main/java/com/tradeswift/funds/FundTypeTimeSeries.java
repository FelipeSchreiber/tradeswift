package com.tradeswift.funds;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Monthly fund-type aggregation and post-RCVM175 class resolution. */
public final class FundTypeTimeSeries {
    private FundTypeTimeSeries() {}
    public static final String UNKNOWN = "DESCONHECIDO";
    private static final Set<String> GENERIC = Set.of("CLASSES - FIF", "CLASSE FIF/FAPI");

    public record DailyType(String cnpj, LocalDate date, String correctedType, String source) {}
    public record FundMonth(String cnpj, String yearMonth, String category, boolean inferred,
                            Map<String, Object> extras) {}
    public record ClassHistory(String cnpj, String category, LocalDate start, LocalDate end) {}
    public record CategoryCount(String yearMonth, String category, boolean inferred, int fundCount) {}
    public record UnknownPercentage(String yearMonth, double percentage, int unknownCount, int totalCount) {}
    public record TimeSeries(List<CategoryCount> counts, List<UnknownPercentage> unknownPercentage) {}

    /** Retains the last reported snapshot for each fund and calendar month. */
    public static List<FundMonth> collapseToFundMonths(List<DailyType> dailyRows) {
        if (dailyRows == null) throw new IllegalArgumentException("daily rows are required");
        Map<String, IndexedType> closing = new HashMap<>();
        for (int i = 0; i < dailyRows.size(); i++) {
            DailyType row = dailyRows.get(i);
            String month = YearMonth.from(row.date()).toString();
            String key = row.cnpj() + "\u0000" + month;
            var prior = closing.get(key);
            if (prior == null || !row.date().isBefore(prior.daily().date()))
                closing.put(key, new IndexedType(i, row, month));
        }
        List<IndexedType> selected = new ArrayList<>(closing.values());
        selected.sort(Comparator.comparing((IndexedType row) -> row.daily.date()).thenComparingInt(row -> row.index));
        List<FundMonth> result = new ArrayList<>(selected.size());
        for (IndexedType row : selected)
            result.add(new FundMonth(row.daily.cnpj(), row.month, row.daily.correctedType(),
                    "preenchido_proximo".equals(row.daily.source()), Map.of()));
        return result;
    }

    /** Replaces generic post-reform type labels with the category valid on the 15th of the month. */
    public static List<FundMonth> resolveCategories(List<FundMonth> fundMonths, List<ClassHistory> history) {
        if (fundMonths == null || history == null) throw new IllegalArgumentException("fund months and history are required");
        Map<String, List<ClassHistory>> byCnpj = new HashMap<>();
        for (ClassHistory row : history) if (row.start() != null)
            byCnpj.computeIfAbsent(row.cnpj(), ignored -> new ArrayList<>()).add(row);
        byCnpj.values().forEach(rows -> rows.sort(Comparator.comparing(ClassHistory::start)));
        List<FundMonth> result = new ArrayList<>(fundMonths.size());
        for (FundMonth month : fundMonths) {
            if (!GENERIC.contains(month.category())) { result.add(month); continue; }
            LocalDate asOf = YearMonth.parse(month.yearMonth()).atDay(15);
            ClassHistory selected = null;
            for (ClassHistory row : byCnpj.getOrDefault(month.cnpj(), List.of())) {
                if (row.start().isAfter(asOf)) break;
                selected = row;
            }
            String category = selected != null && selected.category() != null
                    && (selected.end() == null || !selected.end().isBefore(asOf))
                    ? "RCVM175: " + selected.category() : month.category();
            result.add(new FundMonth(month.cnpj(), month.yearMonth(), category, month.inferred(), month.extras()));
        }
        return result;
    }

    public static TimeSeries buildTimeSeries(List<FundMonth> fundMonths) {
        Map<CountKey, Integer> counts = new HashMap<>();
        Map<String, Set<String>> totals = new HashMap<>(), unknown = new HashMap<>();
        for (FundMonth row : fundMonths) {
            totals.computeIfAbsent(row.yearMonth(), ignored -> new HashSet<>()).add(row.cnpj());
            if (UNKNOWN.equals(row.category()))
                unknown.computeIfAbsent(row.yearMonth(), ignored -> new HashSet<>()).add(row.cnpj());
            else counts.merge(new CountKey(row.yearMonth(), row.category(), row.inferred()), 1, Integer::sum);
        }
        List<CategoryCount> categoryCounts = counts.entrySet().stream()
                .map(entry -> new CategoryCount(entry.getKey().month, entry.getKey().category,
                        entry.getKey().inferred, entry.getValue()))
                .sorted(Comparator.comparing(CategoryCount::yearMonth).thenComparing(CategoryCount::category)
                        .thenComparing(CategoryCount::inferred)).toList();
        List<UnknownPercentage> percentages = new ArrayList<>();
        totals.keySet().stream().sorted().forEach(month -> {
            int total = totals.get(month).size(), missing = unknown.getOrDefault(month, Set.of()).size();
            double percent = total == 0 ? Double.NaN
                    : BigDecimal.valueOf((double) missing / total * 100.0).setScale(2, RoundingMode.HALF_EVEN).doubleValue();
            percentages.add(new UnknownPercentage(month, percent, missing, total));
        });
        return new TimeSeries(categoryCounts, percentages);
    }

    private record IndexedType(int index, DailyType daily, String month) {}
    private record CountKey(String month, String category, boolean inferred) {}
}
