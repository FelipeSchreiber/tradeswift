package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CvmOpenFundsCollectorTest {
    @Test void plansAnnualHistoryAndMonthlyArchivesThroughTwoBrazilBusinessDaysAgo() {
        var jobs = CvmOpenFundsCollector.plan(2019, LocalDate.parse("2024-01-03"));
        assertEquals(38, jobs.size());
        assertEquals("inf_diario_fi_2019.zip", jobs.getFirst().filename());
        assertEquals("inf_diario_fi_202312.zip", jobs.getLast().filename());
        assertTrue(jobs.getLast().monthly());
        assertEquals("https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/HIST/inf_diario_fi_2020.zip",
                jobs.get(1).uri().toString());
    }

    @Test void appliesNationalBrazilianPublicHolidays() {
        assertFalse(CvmOpenFundsCollector.isBrazilBusinessDay(LocalDate.parse("2024-01-01")));
        assertFalse(CvmOpenFundsCollector.isBrazilBusinessDay(LocalDate.parse("2024-03-29")));
        assertFalse(CvmOpenFundsCollector.isBrazilBusinessDay(LocalDate.parse("2024-11-20")));
        assertTrue(CvmOpenFundsCollector.isBrazilBusinessDay(LocalDate.parse("2023-11-20")));
        assertEquals(LocalDate.parse("2023-12-29"), CvmOpenFundsCollector.twoBusinessDaysAgo(LocalDate.parse("2024-01-03")));
    }
}
