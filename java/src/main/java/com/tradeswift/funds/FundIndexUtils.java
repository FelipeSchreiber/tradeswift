package com.tradeswift.funds;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** AUM-weighted fund indices from data/processors/funds/_utils.py. */
public final class FundIndexUtils {
    private FundIndexUtils() {}

    public record QuotaRow(String cnpj, LocalDate date, Double quota, Double aum) {}
    public record FundNavRow(String cnpj, int id, Integer masterReference, boolean quantFund,
                             LocalDate date, Double quota, Double aum) {}
    public record IndexPoint(LocalDate date, Double percentageChange, Double sameBaseIndex) {}

    /** generate_index: filters strictly after startDay, computes quota returns, then weights by AUM. */
    public static List<IndexPoint> generateIndex(List<QuotaRow> rows, LocalDate startDay,
                                                  Set<String> cnpjs, boolean equalRisk) {
        if (equalRisk) throw new IllegalStateException("equal_risk index is under development");
        Map<String, Double> previousQuota = new HashMap<>();
        Map<LocalDate, DailyAggregate> byDate = new TreeMap<>();
        for (QuotaRow row : rows) {
            if (!row.date().isAfter(startDay) || (cnpjs != null && !cnpjs.isEmpty() && !cnpjs.contains(row.cnpj()))) continue;
            Double previous = previousQuota.get(row.cnpj());
            Double current = row.quota();
            Double effective = current == null || current.isNaN() ? previous : current;
            Double change = previous == null || effective == null ? null : effective / previous - 1.0;
            if (current != null && !current.isNaN()) previousQuota.put(row.cnpj(), current);
            DailyAggregate aggregate = byDate.computeIfAbsent(row.date(), ignored -> new DailyAggregate());
            if (row.aum() != null && !row.aum().isNaN()) {
                aggregate.weight += row.aum();
                if (change != null && !change.isNaN()) aggregate.weightedReturn += change * row.aum();
            }
        }
        List<IndexPoint> result = new ArrayList<>(byDate.size());
        double cumulativeProduct = 1.0;
        for (var entry : byDate.entrySet()) {
            DailyAggregate aggregate = entry.getValue();
            Double change = aggregate.weight == 0.0 ? Double.NaN : aggregate.weightedReturn / aggregate.weight;
            Double sameBase = null;
            if (change != null && !change.isNaN()) {
                cumulativeProduct *= 1.0 + change;
                sameBase = cumulativeProduct - 1.0;
            }
            result.add(new IndexPoint(entry.getKey(), change, sameBase));
        }
        return result;
    }

    /** Replaces feeder AUM with its matched master AUM and removes master duplicates. */
    public static List<FundNavRow> masterAdjustedRows(List<FundNavRow> rows) {
        Set<Integer> masterIds = new HashSet<>();
        for (FundNavRow row : rows) if (row.masterReference() != null) masterIds.add(row.masterReference());
        List<FundNavRow> selected = rows.stream().filter(row -> masterIds.contains(row.id()) || row.quantFund()).toList();
        List<FundNavRow> replaced = new ArrayList<>(selected.size());
        for (FundNavRow row : selected) {
            Double aum = row.aum();
            if (row.masterReference() != null) {
                for (FundNavRow master : selected) {
                    if (master.id() == row.masterReference() && master.date().equals(row.date())) {
                        aum = master.aum();
                        break;
                    }
                }
            }
            if (!masterIds.contains(row.id()))
                replaced.add(new FundNavRow(row.cnpj(), row.id(), row.masterReference(), row.quantFund(), row.date(), row.quota(), aum));
        }
        return replaced;
    }

    public static List<IndexPoint> quantFeederIndex(List<FundNavRow> rows, LocalDate baselineDate) {
        return generateIndex(rows.stream().filter(FundNavRow::quantFund)
                .map(row -> new QuotaRow(row.cnpj(), row.date(), row.quota(), row.aum())).toList(), baselineDate, Set.of(), false);
    }

    public static List<IndexPoint> quantMasterIndex(List<FundNavRow> rows, LocalDate baselineDate) {
        return generateIndex(masterAdjustedRows(rows).stream()
                .map(row -> new QuotaRow(row.cnpj(), row.date(), row.quota(), row.aum())).toList(), baselineDate, Set.of(), false);
    }

    private static final class DailyAggregate { double weight; double weightedReturn; }
}
