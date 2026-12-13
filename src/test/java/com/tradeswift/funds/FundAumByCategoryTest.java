package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FundAumByCategoryTest {
    @Test void takesMonthlyClosingSnapshotAndAttachesExactDateAum() {
        var snapshots = FundAumByCategory.closingSnapshots(List.of(
                new FundAumByCategory.SnapshotInput("A", date("2024-01-02"), "FIF"),
                new FundAumByCategory.SnapshotInput("A", date("2024-01-31"), "FII"),
                new FundAumByCategory.SnapshotInput("B", date("2024-01-30"), "FIP")));
        assertEquals(List.of(date("2024-01-30"), date("2024-01-31")), snapshots.stream().map(FundAumByCategory.Snapshot::date).toList());
        var attached = FundAumByCategory.attachPatrimony(snapshots, List.of(
                new FundAumByCategory.NavSnapshot("B", date("2024-01-30"), "", "", null),
                new FundAumByCategory.NavSnapshot("B", date("2024-01-30"), "", "", 70.0),
                new FundAumByCategory.NavSnapshot("A", date("2024-01-31"), "", "", 100.0),
                new FundAumByCategory.NavSnapshot("A", date("2024-01-31"), "", "", 50.0)));
        assertEquals(null, attached.get(0).aum());
        assertEquals(100.0, attached.get(1).aum());
    }

    @Test void aggregatesCotasAndSplitsFeederAndDiversifiedAumPerMonth() {
        var totals = FundAumByCategory.monthlyCotasTotals(List.of(
                new FundAumByCategory.CdaPosition("A", date("2024-01-01"), "Cotas de Fundos", 20.0),
                new FundAumByCategory.CdaPosition("A", date("2024-01-20"), "cotas de fundos", 10.0),
                new FundAumByCategory.CdaPosition("B", date("2024-01-01"), "cotas de fundos", 30.0),
                new FundAumByCategory.CdaPosition("B", date("2024-01-01"), "ações", 90.0)));
        assertEquals(30.0, totals.get("A" + (char) 0 + "2024-01"));
        var rows = List.of(
                new FundAumByCategory.AumRow("A", "2024-01", "FIF", "Feeder", true, 100.0),
                new FundAumByCategory.AumRow("B", "2024-01", "FIF", "Principal (diversificado)", false, 100.0),
                new FundAumByCategory.AumRow("C", "2024-01", "FII", "Master", false, 50.0));
        var feederSplit = FundAumByCategory.splitFeeders(rows, totals);
        assertEquals(3, feederSplit.size());
        assertEquals(70.0, feederSplit.get(2).aum());
        var fofSplit = FundAumByCategory.splitFundsOfFunds(rows, totals);
        assertEquals(4, fofSplit.size());
        assertEquals("FoF (diversificado)", fofSplit.get(2).category());
        assertEquals(30.0, fofSplit.get(2).aum());
        assertEquals(70.0, fofSplit.get(3).aum());
    }

    private static LocalDate date(String value) { return LocalDate.parse(value); }
}
