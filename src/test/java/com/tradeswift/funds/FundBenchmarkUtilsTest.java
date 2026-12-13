package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FundBenchmarkUtilsTest {
    @Test void rebasesIndicesAndSubtractsExactDateCdiRates() {
        var treated = FundBenchmarkUtils.treatIndex(List.of(
                new FundBenchmarkUtils.IndexValue(date("2024-01-01"), 100.0),
                new FundBenchmarkUtils.IndexValue(date("2024-01-02"), 101.0),
                new FundBenchmarkUtils.IndexValue(date("2024-01-03"), 100.5)), date("2024-01-02"), date("2024-01-03"));
        assertEquals(0.0, treated.get(0).sameBaseValue());
        assertEquals(100.5 / 101.0 - 1.0, treated.get(1).sameBaseValue(), 1e-12);
        var excess = FundBenchmarkUtils.calculateExcessReturn(
                List.of(new FundBenchmarkUtils.FundReturn(date("2024-01-03"), -.004)),
                List.of(new FundBenchmarkUtils.CdiRate(date("2024-01-03"), .002)));
        assertEquals(-.006, excess.get(0).value(), 1e-12);
        assertThrows(IllegalArgumentException.class, () -> FundBenchmarkUtils.calculateExcessReturn(
                List.of(new FundBenchmarkUtils.FundReturn(date("2024-01-03"), 0.0)), List.of()));
    }

    @Test void computes63ObservationAumRange() {
        var values = new java.util.ArrayList<FundBenchmarkUtils.NavValue>();
        for (int i = 0; i < 64; i++) values.add(new FundBenchmarkUtils.NavValue("A", date("2024-01-01").plusDays(i), (double) i));
        var variations = FundBenchmarkUtils.calculateThreeMonthVariation(values);
        assertEquals(62.0, variations.get(62).threeMonthVariation());
        assertEquals(62.0, variations.get(63).threeMonthVariation());
    }

    private static LocalDate date(String value) { return LocalDate.parse(value); }
}
