package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FundSeriesPerformanceTest {
    @Test void rebasesAtFirstOrExplicitDateAndComputesFundComparisonReturns() {
        var rows = List.of(
                observation("A", "2024-01-02", "Alpha", 10.0),
                observation("A", "2024-01-01", "Alpha", 8.0),
                observation("A", "2024-01-03", "Alpha", 11.0),
                observation("B", "2024-01-01", "Beta", 5.0));
        var indexed = FundSeriesPerformance.makeSameBaseIndex(rows.subList(0, 3), LocalDate.parse("2024-01-01"), true, false);
        assertEquals(.0, indexed.get(0).sameBaseQuota());
        assertEquals(.25, indexed.get(1).sameBaseQuota());
        var compared = FundSeriesPerformance.returnFundsCompared(rows, List.of("A"));
        assertEquals(3, compared.size());
        assertEquals(null, compared.get(0).percentageChange());
        assertEquals(.25, compared.get(1).percentageChange(), 1e-12);
        assertEquals(.1, compared.get(2).percentageChange(), 1e-12);
        assertEquals(.375, compared.get(2).sameBaseQuota(), 1e-12);
    }

    private static FundSeriesPerformance.Observation observation(String cnpj, String date, String name, double quota) {
        return new FundSeriesPerformance.Observation(cnpj, LocalDate.parse(date), name, quota);
    }
}
