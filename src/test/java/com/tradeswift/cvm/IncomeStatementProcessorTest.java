package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class IncomeStatementProcessorTest {
    @Test void buildsAnnualYtdAndQuarterlyLtmWithLatestFilingAndDvaSign() {
        var rows = List.of(
                row("DRE", "3.01", "Receita de venda", "100", "2023-01-01", "2023-12-31", "2024-03-01", "1", "con"),
                row("DRE", "3.01", "Receita de venda", "110", "2023-01-01", "2023-12-31", "2024-04-01", "2", "con"),
                row("DRE", "3.01", "Receita acumulada parcial", "999", "2023-10-01", "2023-12-31", "2024-04-01", "2", "con"),
                row("DRE", "3.01", "Receita de venda", "25", "2023-01-01", "2023-03-31", "2023-05-01", "1", "con"),
                row("DRE", "3.01", "Receita de venda", "40", "2024-01-01", "2024-03-31", "2024-05-01", "1", "con"),
                row("DVA", "7.04.01", "Depreciação, amortização e exaustão", "-2", "2024-01-01", "2024-03-31", "2024-05-01", "1", "con"),
                row("DRE", "3.01", "Comparativo", "500", "2024-01-01", "2024-03-31", "2024-05-01", "1", "PENÚLTIMO", "con"),
                row("DRE", "3.01", "Lucro do período", "0", "2024-01-01", "2024-03-31", "2024-05-01", "1", "ind"));
        var built = IncomeStatementProcessor.build(rows);
        var revenueFy = built.stream().filter(r -> r.endDate().equals(LocalDate.parse("2023-12-31"))).findFirst().orElseThrow();
        var revenueQuarter = built.stream().filter(r -> r.item().equals("receita") && r.endDate().equals(LocalDate.parse("2024-03-31"))).findFirst().orElseThrow();
        var da = built.stream().filter(r -> r.item().equals("da")).findFirst().orElseThrow();
        assertEquals(110.0, revenueFy.ytd());
        assertEquals(110.0, revenueFy.ltm());
        assertEquals(125.0, revenueQuarter.ltm());
        assertEquals(2.0, da.ytd());
        assertNull(da.ltm());
        assertEquals(4, built.size());
        assertEquals("2024T1", revenueQuarter.quarter());
    }

    private static IncomeStatementProcessor.Input row(String statement, String code, String description,
            String value, String start, String end, String refer, String version, String order, String scope) {
        return new IncomeStatementProcessor.Input("12.345.678/0001-00", LocalDate.parse(refer), version,
                "Acme", "123", "UNIDADE", order, LocalDate.parse(start), LocalDate.parse(end), code,
                description, value, statement, scope);
    }
    private static IncomeStatementProcessor.Input row(String statement, String code, String description,
            String value, String start, String end, String refer, String version, String scope) {
        return row(statement, code, description, value, start, end, refer, version, "ÚLTIMO", scope);
    }
}
