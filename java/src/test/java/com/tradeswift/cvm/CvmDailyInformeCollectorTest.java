package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmDailyInformeCollectorTest {
    @TempDir Path directory;

    @Test void appendsIncrementalRowsInExistingSchemaAndCleansInputs() throws Exception {
        Path combined = directory.resolve("combined_data.csv");
        Files.writeString(combined, "DT_COMPTC,CNPJ_FUNDO,VALOR,NOME\n"
                + "2024-01-05,existing,2,old\n");
        Path extracted = directory.resolve("inf_diario_202401.csv");
        String raw = "DT_COMPTC;CNPJ_FUNDO_CLASSE;NOME\n"
                + "2024-01-04;old;before\n"
                + "2024-01-06;new;Jos\u00e9\n"
                + "not-a-date;invalid;skip\n";
        Files.writeString(extracted, raw, Charset.forName("ISO-8859-1"));
        Path archive = directory.resolve("archive.zip");
        Files.writeString(archive, "temporary");

        assertEquals(LocalDate.parse("2024-01-05"), CvmDailyInformeCollector.lastDate(combined));
        assertEquals(1, CvmDailyInformeCollector.appendExtractedCsvs(
                directory, combined, LocalDate.parse("2024-01-05")));
        String result = Files.readString(combined);
        assertTrue(result.contains("2024-01-06,new,"));
        assertFalse(result.contains("2024-01-04"));
        assertFalse(result.contains("not-a-date"));
        assertTrue(result.contains("Jos\u00e9"), result);
        assertFalse(Files.exists(extracted));
        assertFalse(Files.exists(archive));
        assertEquals(LocalDate.parse("2024-01-06"), CvmDailyInformeCollector.lastDate(combined));
    }

    @Test void truncateKeepsDatesAtOrBeforeCutoffAndUnparseableDates() throws Exception {
        Path combined = directory.resolve("combined_data.csv");
        Files.writeString(combined, "DT_COMPTC,value\n2024-01-01,old\n2024-01-06,new\nbad,invalid\n,missing\n");
        long[] counts = CvmDailyInformeCollector.truncateAfter(combined, LocalDate.parse("2024-01-03"));
        assertEquals(3, counts[0]);
        assertEquals(1, counts[1]);
        String output = Files.readString(combined);
        assertTrue(output.contains("2024-01-01,old"));
        assertFalse(output.contains("2024-01-06"));
        assertTrue(output.contains("bad,invalid"));
        assertTrue(output.contains(",missing"));
    }
}
