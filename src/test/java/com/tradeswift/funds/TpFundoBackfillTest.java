package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TpFundoBackfillTest {
    @Test void fillsShortGapsFromClosestKnownTypeAndMarksLongGapsUnknown() {
        var result = TpFundoBackfill.backfill(List.of(
                row("2", "2020-01-01", "FIP"), row("2", "2020-02-15", null), row("2", "2020-04-01", "FII"),
                row("1", "2000-01-01", null), row("1", "2020-01-01", "FIF")), 90);
        assertEquals("1", result.get(0).cnpj());
        assertEquals(TpFundoBackfill.UNKNOWN, result.get(0).correctedType());
        assertEquals("FIP", result.get(3).correctedType());
        assertEquals("preenchido_proximo", result.get(3).source());
    }

    @Test void tiesChoosePreviousAndStructuralFallbackRejectsFi() {
        var rows = TpFundoBackfill.backfill(List.of(
                row("123", "2020-01-01", "FIP"), row("123", "2020-01-11", null), row("123", "2020-01-21", "FII"),
                row("00000000000045", "2020-01-01", null), row("00000000000046", "2020-01-01", null)), 10);
        assertEquals("FIP", rows.get(3).correctedType());
        var resolved = TpFundoBackfill.applyStructuralRegister(rows, Map.of(
                "00000000000123", "FI", "00000000000045", "FIDC", "00000000000046", "FI"));
        assertEquals("FIDC", resolved.get(0).correctedType());
        assertEquals("cadastro_estrutural", resolved.get(0).source());
        assertEquals(TpFundoBackfill.UNKNOWN, resolved.get(1).correctedType());
        assertEquals("00000000000123", TpFundoBackfill.normalizeCnpj("12.3"));
    }

    private static TpFundoBackfill.Observation row(String cnpj, String date, String type) {
        return new TpFundoBackfill.Observation(cnpj, LocalDate.parse(date), type);
    }
}
