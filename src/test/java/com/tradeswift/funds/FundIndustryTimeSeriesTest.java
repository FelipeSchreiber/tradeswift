package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FundIndustryTimeSeriesTest {
    @TempDir Path temp;

    @Test void cancellationDateIsExclusiveAndSameDayCacheSkipsRebuild() throws Exception {
        Path input = temp.resolve("registro_fundo.csv");
        Files.writeString(input, "CNPJ_Fundo;Data_Registro;Data_Cancelamento\n"
                + "1;2024-01-01;2024-01-04\n2;2024-01-02;\n3;2024-01-02;2024-01-02\n", StandardCharsets.ISO_8859_1);
        assertEquals(List.of(new FundIndustryTimeSeries.Point(java.time.LocalDate.parse("2024-01-01"), 1),
                        new FundIndustryTimeSeries.Point(java.time.LocalDate.parse("2024-01-02"), 2),
                        new FundIndustryTimeSeries.Point(java.time.LocalDate.parse("2024-01-03"), 2),
                        new FundIndustryTimeSeries.Point(java.time.LocalDate.parse("2024-01-04"), 1)),
                FundIndustryTimeSeries.build(input));
        Path output = temp.resolve("time_series.csv");
        assertTrue(FundIndustryTimeSeries.updateIfStale(input, output));
        assertEquals(",0\n2024-01-01,1\n2024-01-02,2\n2024-01-03,2\n2024-01-04,1\n", Files.readString(output));
        assertFalse(FundIndustryTimeSeries.updateIfStale(input, output));
    }
}
