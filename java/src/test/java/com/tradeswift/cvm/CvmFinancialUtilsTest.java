package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CvmFinancialUtilsTest {
    @Test void normalizesPortugueseDescriptionsAndQuarterBoundaries() {
        assertEquals("patrimonio liquido", CvmFinancialUtils.normDescription(" Patrimônio Líquido "));
        assertEquals("2024T1", CvmFinancialUtils.quarterLabel(2024, 3));
        assertEquals("2024T2", CvmFinancialUtils.quarterLabel(2024, 4));
        assertEquals("2024T4", CvmFinancialUtils.quarterLabel(2024, 12));
        org.junit.jupiter.api.Assertions.assertTrue(CvmFinancialUtils.isEquityDescription("Patrimônio Líquido Consolidado"));
        assertEquals("receita", CvmFinancialUtils.incomeStatementItem("3.01", "anything"));
        assertEquals("ebit", CvmFinancialUtils.incomeStatementItem("3.99", "Resultado antes do resultado financeiro e tributos"));
        assertEquals("lucro_liquido", CvmFinancialUtils.incomeStatementItem("3.99", "Lucro líquido do período"));
        assertNull(CvmFinancialUtils.incomeStatementItem("3.99", "Lucro antes do período"));
    }

    @Test void filtersComparativeRowsAndScalesMonetaryAmounts() {
        var current = new LinkedHashMap<String, Object>(); current.put("ORDEM_EXERC", "ÚLTIMO");
        var prior = new LinkedHashMap<String, Object>(); prior.put("ORDEM_EXERC", "Penúltimo");
        var missing = new LinkedHashMap<String, Object>(); missing.put("ORDEM_EXERC", null);
        assertEquals(List.of(current, missing), CvmFinancialUtils.currentOnly(List.of(current, prior, missing)));
        assertEquals(1_250_000.0, CvmFinancialUtils.toReais("1.25", "MILHAO"));
        assertEquals(2_000.0, CvmFinancialUtils.toReais("2", "MIL"));
        assertEquals(3.0, CvmFinancialUtils.toReais("3", "unexpected"));
        assertNull(CvmFinancialUtils.toReais("bad", "MIL"));
    }

    @Test void keepsNewestReferDateThenVersionPerKey() {
        var filings = List.of(
                filing("2024-03-01", "2", "old"),
                filing("2024-04-01", "1", "new-date"),
                filing("2024-04-01", "3", "new-version"),
                filing("2024-04-01", "bad", "bad-version"));
        var result = CvmFinancialUtils.keepLatestFiling(filings, List.of("CD_CVM", "CD_CONTA"));
        assertEquals(List.of("new-version"), result.stream().map(row -> row.values().get("label")).toList());
    }

    private static CvmFinancialUtils.Filing filing(String date, String version, String label) {
        return new CvmFinancialUtils.Filing(Map.of("DT_REFER", date, "VERSAO", version,
                "CD_CVM", "123", "CD_CONTA", "1.01", "label", label));
    }
}
