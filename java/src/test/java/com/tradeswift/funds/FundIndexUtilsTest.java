package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FundIndexUtilsTest {
    @Test void buildsAumWeightedIndexAndCarriesMasterAssetsThroughFeeder() {
        var rows = List.of(
                row("master", 10, null, false, "2024-01-01", 100.0, 1000.0),
                row("master", 10, null, false, "2024-01-02", 110.0, 1100.0),
                row("feeder", 11, 10, true, "2024-01-01", 1000.0, 200.0),
                row("feeder", 11, 10, true, "2024-01-02", 1050.0, 300.0),
                row("solo", 12, null, true, "2024-01-01", 10.0, 100.0),
                row("solo", 12, null, true, "2024-01-02", 11.0, 100.0));
        var adjusted = FundIndexUtils.masterAdjustedRows(rows);
        assertEquals(4, adjusted.size());
        assertEquals(1100.0, adjusted.get(1).aum());
        var index = FundIndexUtils.quantMasterIndex(rows, LocalDate.parse("2023-12-31"));
        assertEquals(2, index.size());
        assertEquals(0.0, index.get(0).percentageChange(), 1e-12);
        assertEquals(.0541666666667, index.get(1).percentageChange(), 1e-10);
        assertEquals(.0541666666667, index.get(1).sameBaseIndex(), 1e-10);

        var filtered = FundIndexUtils.generateIndex(List.of(
                new FundIndexUtils.QuotaRow("A", LocalDate.parse("2024-01-01"), 2.0, 10.0),
                new FundIndexUtils.QuotaRow("B", LocalDate.parse("2024-01-01"), 20.0, 20.0)),
                LocalDate.parse("2023-12-31"), Set.of("A"), false);
        assertEquals(1, filtered.size());
        assertEquals(0.0, filtered.get(0).percentageChange(), 1e-12);
    }

    private static FundIndexUtils.FundNavRow row(String cnpj, int id, Integer master, boolean quant,
                                                  String date, double quota, double aum) {
        return new FundIndexUtils.FundNavRow(cnpj, id, master, quant, LocalDate.parse(date), quota, aum);
    }
}
