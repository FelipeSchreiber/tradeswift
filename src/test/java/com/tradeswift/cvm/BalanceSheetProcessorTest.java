package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class BalanceSheetProcessorTest {
    @Test void filtersAndNormalizesBalanceRowsThenKeepsLatestRefiling() {
        var rows = List.of(
                row("2024-04-01", "2", "1.01", "Current assets", "1.5", "S", "ÚLTIMO", "con"),
                row("2024-05-01", "1", "1.01", "Current assets", "2", "S", "ÚLTIMO", "con"),
                row("2024-04-01", "1", "1.01.01", "Caixa", "3", "S", "ÚLTIMO", "con"),
                row("2024-04-01", "1", "1.01.03", "Other cash", "4", "S", "ÚLTIMO", "con"),
                row("2024-04-01", "1", "2.07", "Patrimônio Líquido", "5", "S", "ÚLTIMO", "ind"),
                row("2024-04-01", "3", "1.01", "Comparative", "100", "S", "PENÚLTIMO", "con"));
        var built = BalanceSheetProcessor.build(rows);
        assertEquals(3, built.size());
        assertEquals(2_000.0, built.get(0).value());
        assertEquals("2024T1", built.get(0).quarter());
        assertEquals(true, built.get(2).equity());
        assertEquals("Caixa", built.get(1).accountDescription());
        var companies = BalanceSheetProcessor.companiesIndex(built);
        assertEquals(1, companies.size());
        assertEquals(1, companies.get(0).periodCount());
        assertEquals("con,ind", companies.get(0).scopes());
    }

    private static BalanceSheetProcessor.Input row(String refer, String version, String account,
            String description, String value, String standardized, String order, String scope) {
        return new BalanceSheetProcessor.Input("12.345.678/0001-00", LocalDate.parse(refer), version,
                "Acme", "123", "MIL", order, LocalDate.parse("2024-03-31"), account, description,
                value, standardized, "passivo", scope);
    }
}
