package com.tradeswift.funds;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** CDI/IHFA normalization, excess-return join and rolling NAV variation helpers. */
public final class FundBenchmarkUtils {
    private FundBenchmarkUtils() {}
    public record IndexValue(LocalDate date, Double value) {}
    public record TreatedIndex(LocalDate date, Double value, Double sameBaseValue, Double percentageChange) {}
    public record FundReturn(LocalDate date, Double percentageChange) {}
    public record ComparisonReturn(LocalDate date, Double value) {}
    public record CdiRate(LocalDate date, Double dailyReturn) {}
    public record ExcessReturn(LocalDate date, Double value) {}
    public record NavValue(String cnpj, LocalDate date, Double aum) {}
    public record NavVariation(String cnpj, LocalDate date, Double aum, Double threeMonthVariation) {}

    /** calculate_information_ratio_of_series with aligned dates and optional benchmark filters. */
    public static double calculateInformationRatio(List<FundReturn> fund, List<FundReturn> benchmark,
            boolean onlyPositive, boolean onlyNegative, List<ComparisonReturn> comparison) {
        Map<LocalDate, List<Double>> benchmarkByDate = new HashMap<>();
        for (FundReturn row : benchmark) if (valid(row.percentageChange()))
            benchmarkByDate.computeIfAbsent(row.date(), ignored -> new ArrayList<>()).add(row.percentageChange());
        Map<LocalDate, List<Double>> comparisonByDate = new HashMap<>();
        if (comparison != null) for (ComparisonReturn row : comparison) if (valid(row.value()))
            comparisonByDate.computeIfAbsent(row.date(), ignored -> new ArrayList<>()).add(row.value());

        List<Double> active = new ArrayList<>();
        double fundMean = 0, benchmarkMean = 0;
        for (FundReturn row : fund) {
            if (!valid(row.percentageChange())) continue;
            List<Double> benchmarkValues = benchmarkByDate.get(row.date());
            if (benchmarkValues == null) continue;
            for (Double benchmarkValue : benchmarkValues) {
                if (onlyPositive && !(benchmarkValue > 0)) continue;
                if (onlyNegative && !(benchmarkValue < 0)) continue;
                if (comparison != null && !comparison.isEmpty()) {
                    List<Double> comparisonValues = comparisonByDate.get(row.date());
                    if (comparisonValues == null) continue;
                    for (Double comparisonValue : comparisonValues) if (comparisonValue < 0) {
                        active.add(row.percentageChange() - benchmarkValue);
                        fundMean += row.percentageChange(); benchmarkMean += benchmarkValue;
                    }
                } else {
                    active.add(row.percentageChange() - benchmarkValue);
                    fundMean += row.percentageChange(); benchmarkMean += benchmarkValue;
                }
            }
        }
        if (active.isEmpty()) return Double.NaN;
        fundMean /= active.size(); benchmarkMean /= active.size();
        double differenceMean = active.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
        double squared = 0;
        for (double value : active) squared += (value - differenceMean) * (value - differenceMean);
        double trackingError = active.size() < 2 ? Double.NaN : Math.sqrt(squared / (active.size() - 1)) * Math.sqrt(252.0);
        return (fundMean * 252.0 - benchmarkMean * 252.0) / trackingError;
    }

    private static boolean valid(Double value) { return value != null && !value.isNaN(); }

    /** treat_cdi/treat_ihfa: base at the first observation on/after the baseline date. */
    public static List<TreatedIndex> treatIndex(List<IndexValue> input, LocalDate baseline,
                                                 LocalDate removeAfterInclusive) {
        List<IndexValue> sorted = new ArrayList<>(input);
        sorted.sort(Comparator.comparing(IndexValue::date));
        List<IndexValue> selected = sorted.stream().filter(row -> !row.date().isBefore(baseline)
                && (removeAfterInclusive == null || !row.date().isAfter(removeAfterInclusive))).toList();
        if (selected.isEmpty()) throw new IndexOutOfBoundsException("no benchmark observations at baseline");
        Double initial = selected.get(0).value();
        List<TreatedIndex> result = new ArrayList<>(selected.size());
        Double previous = null;
        for (IndexValue row : selected) {
            Double sameBase = row.value() == null || initial == null || initial.isNaN() || row.value().isNaN()
                    ? null : row.value() / initial - 1.0;
            Double effective = row.value() == null || row.value().isNaN() ? previous : row.value();
            Double change = previous == null || effective == null ? null : effective / previous - 1.0;
            if (row.value() != null && !row.value().isNaN()) previous = row.value();
            result.add(new TreatedIndex(row.date(), row.value(), sameBase, change));
        }
        return result;
    }

    /** Left joins CDI by date and fails if any fund date has no benchmark observation. */
    public static List<ExcessReturn> calculateExcessReturn(List<FundReturn> fundReturns, List<CdiRate> cdi) {
        Map<LocalDate, List<Double>> rates = new HashMap<>();
        for (CdiRate row : cdi) rates.computeIfAbsent(row.date(), ignored -> new ArrayList<>()).add(row.dailyReturn());
        List<ExcessReturn> result = new ArrayList<>();
        for (FundReturn row : fundReturns) {
            List<Double> matching = rates.get(row.date());
            if (matching == null || matching.stream().anyMatch(value -> value == null))
                throw new IllegalArgumentException("There are dates in table_with_returns without corresponding CDI rates");
            for (Double rate : matching)
                result.add(new ExcessReturn(row.date(), row.percentageChange() == null ? null : row.percentageChange() - rate));
        }
        return result;
    }

    /** 63-observation rolling difference between the first and last non-missing AUM. */
    public static List<NavVariation> calculateThreeMonthVariation(List<NavValue> input) {
        List<NavValue> sorted = new ArrayList<>(input);
        sorted.sort(Comparator.comparing(NavValue::cnpj).thenComparing(NavValue::date));
        List<NavVariation> result = new ArrayList<>(sorted.size());
        String previousCnpj = null;
        ArrayDeque<Double> validWindow = new ArrayDeque<>();
        ArrayDeque<Boolean> isMissing = new ArrayDeque<>();
        for (NavValue row : sorted) {
            if (!row.cnpj().equals(previousCnpj)) {
                validWindow.clear(); isMissing.clear(); previousCnpj = row.cnpj();
            }
            boolean missing = row.aum() == null || row.aum().isNaN();
            isMissing.addLast(missing);
            if (!missing) validWindow.addLast(row.aum());
            if (isMissing.size() > 63) {
                boolean droppedMissing = isMissing.removeFirst();
                if (!droppedMissing) validWindow.removeFirst();
            }
            Double variation = validWindow.isEmpty() ? null : validWindow.getLast() - validWindow.getFirst();
            result.add(new NavVariation(row.cnpj(), row.date(), row.aum(), variation));
        }
        return result;
    }
}
