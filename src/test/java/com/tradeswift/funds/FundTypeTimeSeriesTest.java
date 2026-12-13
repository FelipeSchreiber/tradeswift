package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FundTypeTimeSeriesTest {
    @Test void collapsesMonthlyClosingRowsResolvesValidClassesAndCountsUnknowns() {
        var months = FundTypeTimeSeries.collapseToFundMonths(List.of(
                daily("A", "2024-01-02", "FIF", "original"),
                daily("A", "2024-01-31", "CLASSES - FIF", "preenchido_proximo"),
                daily("B", "2024-01-10", "DESCONHECIDO", "desconhecido"),
                daily("A", "2024-02-29", "CLASSE FIF/FAPI", "original")));
        assertEquals(3, months.size());
        assertEquals("CLASSES - FIF", months.get(1).category());
        assertEquals(true, months.get(1).inferred());
        var history = List.of(
                new FundTypeTimeSeries.ClassHistory("A", "Multimercado", LocalDate.parse("2024-01-01"), LocalDate.parse("2024-01-31")),
                new FundTypeTimeSeries.ClassHistory("A", "Renda Fixa", LocalDate.parse("2024-02-01"), null));
        var resolved = FundTypeTimeSeries.resolveCategories(months, history);
        assertEquals("RCVM175: Multimercado", resolved.get(1).category());
        assertEquals("RCVM175: Renda Fixa", resolved.get(2).category());
        assertEquals(Map.of(), resolved.get(1).extras());

        var series = FundTypeTimeSeries.buildTimeSeries(resolved);
        assertEquals(1, series.unknownPercentage().get(0).unknownCount());
        assertEquals(50.0, series.unknownPercentage().get(0).percentage());
        assertEquals(2, series.unknownPercentage().get(0).totalCount());
    }

    private static FundTypeTimeSeries.DailyType daily(String cnpj, String date, String type, String source) {
        return new FundTypeTimeSeries.DailyType(cnpj, LocalDate.parse(date), type, source);
    }
}
