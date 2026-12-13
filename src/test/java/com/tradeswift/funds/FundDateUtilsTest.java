package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FundDateUtilsTest {
    @Test void appliesCalendarMonthAndInclusiveDateWindows() {
        var rows = List.of(
                nav("2024-01-30"), nav("2024-01-31"), nav("2024-02-01"), nav("2024-02-29"), nav("2024-03-01"));
        var january = FundDateUtils.filterCurrentMonth(rows, LocalDate.parse("2024-01-31"));
        assertEquals(List.of("2024-01-31", "2024-02-01"), january.stream().map(row -> row.date().toString()).toList());
        assertEquals(2, FundDateUtils.filterFromDate(rows, LocalDate.parse("2024-02-29")).size());
    }

    @Test void appendsAsqOnceAndFindsLastInputPredecessor() {
        assertEquals(List.of("a", FundDateUtils.ASQ_CNPJ), FundDateUtils.addAsq(List.of("a")));
        assertEquals(List.of(FundDateUtils.ASQ_CNPJ), FundDateUtils.addAsq(List.of(FundDateUtils.ASQ_CNPJ)));
        assertEquals(LocalDate.parse("2024-01-01"), FundDateUtils.findPredecessorDate(
                List.of(LocalDate.parse("2024-01-02"), LocalDate.parse("2024-01-01")), LocalDate.parse("2024-02-01")));
        assertNull(FundDateUtils.findPredecessorDate(List.of(), LocalDate.parse("2024-02-01")));
    }

    private static FundIndexUtils.FundNavRow nav(String date) {
        return new FundIndexUtils.FundNavRow("A", 1, null, false, LocalDate.parse(date), 1.0, 1.0);
    }
}
