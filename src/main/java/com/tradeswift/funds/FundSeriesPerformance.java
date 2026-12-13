package com.tradeswift.funds;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Same-base fund quota normalization from data/processors/funds/_utils.py. */
public final class FundSeriesPerformance {
    private FundSeriesPerformance() {}
    public record Observation(String cnpj, LocalDate date, String fundName, Double quota) {}
    public record IndexedObservation(Observation observation, Double sameBaseQuota) {}
    public record ComparedFund(String cnpj, LocalDate date, String fundName, Double percentageChange,
                               Double sameBaseQuota) {}

    public static List<IndexedObservation> makeSameBaseIndex(List<Observation> input, LocalDate baseDate,
                                                              boolean removeBeforeBaseDate, boolean base100) {
        List<Observation> sorted = new ArrayList<>(input);
        sorted.sort(Comparator.comparing(Observation::date));
        if (sorted.isEmpty()) throw new IndexOutOfBoundsException("cannot normalize an empty fund series");
        LocalDate effectiveBase = baseDate == null ? sorted.get(0).date() : baseDate;
        List<Observation> selected = removeBeforeBaseDate
                ? sorted.stream().filter(row -> !row.date().isBefore(effectiveBase)).toList() : sorted;
        Double initial = null;
        boolean baseFound = false;
        for (Observation row : selected) if (row.date().equals(effectiveBase)) { initial = row.quota(); baseFound = true; break; }
        if (removeBeforeBaseDate && !selected.isEmpty()) { initial = selected.get(0).quota(); baseFound = true; }
        if (selected.isEmpty() || !baseFound) throw new IndexOutOfBoundsException("base date has no quota value");
        List<IndexedObservation> result = new ArrayList<>(selected.size());
        for (Observation row : selected) {
            Double value = row.quota() == null || row.quota().isNaN() || initial == null || initial.isNaN()
                    ? null : row.quota() / initial * 100.0;
            if (value != null && !base100) value = (value - 100.0) / 100.0;
            result.add(new IndexedObservation(row, value));
        }
        return result;
    }

    /** return_funds_compared: each requested fund is independently rebased and kept in request order. */
    public static List<ComparedFund> returnFundsCompared(List<Observation> database, List<String> cnpjs) {
        List<ComparedFund> result = new ArrayList<>();
        for (String cnpj : cnpjs) {
            List<Observation> observations = database.stream().filter(row -> row.cnpj().equals(cnpj)).toList();
            List<IndexedObservation> indexed = makeSameBaseIndex(observations, null, true, false);
            Double previous = null;
            for (IndexedObservation row : indexed) {
                Double quota = row.observation().quota();
                Double effective = quota == null || quota.isNaN() ? previous : quota;
                Double change = previous == null || effective == null ? null : effective / previous - 1.0;
                if (quota != null && !quota.isNaN()) previous = quota;
                result.add(new ComparedFund(cnpj, row.observation().date(), row.observation().fundName(), change,
                        row.sameBaseQuota()));
            }
        }
        return result;
    }
}
