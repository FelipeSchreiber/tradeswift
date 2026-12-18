package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmOpenFundDataFilesTest {
    @TempDir Path temp;

    @Test void mergesSupportedYearsUnionsColumnsAndBackfillsFundCnpj() throws Exception {
        Path input = Files.createDirectories(temp.resolve("extracted"));
        Files.writeString(input.resolve("inf_diario_fi_2020.csv"),
                "CNPJ_FUNDO;DT_COMPTC;VL_QUOTA;CNPJ_FUNDO_CLASSE\n;2020-01-02;1.25;class-1\n",
                StandardCharsets.ISO_8859_1);
        Files.writeString(input.resolve("inf_diario_fi_2025.csv"),
                "CNPJ_FUNDO;DT_COMPTC;VL_PATRIM_LIQ;CNPJ_FUNDO_CLASSE\nfund-2;2025-05-01;500;\n",
                StandardCharsets.ISO_8859_1);
        Files.writeString(input.resolve("inf_diario_fi_2019.csv"),
                "CNPJ_FUNDO;DT_COMPTC;CNPJ_FUNDO_CLASSE\nignored;2019-01-01;x\n",
                StandardCharsets.ISO_8859_1);
        var data = CvmOpenFundDataFiles.gather(input);
        assertEquals(2, data.rows().size());
        assertTrue(data.columns().contains("VL_QUOTA"));
        assertTrue(data.columns().contains("VL_PATRIM_LIQ"));
        assertEquals("class-1", data.rows().getFirst().get("CNPJ_FUNDO"));
        assertNull(data.rows().getFirst().get("VL_PATRIM_LIQ"));
        Path output = temp.resolve("combined_data.csv");
        CvmOpenFundDataFiles.writeCombined(output, data);
        String saved = Files.readString(output);
        assertFalse(saved.contains("CNPJ_FUNDO;")); // Output is standard comma-separated CSV.
        assertTrue(saved.startsWith("CNPJ_FUNDO,DT_COMPTC"));
        assertFalse(saved.contains("ignored"));
        assertTrue(saved.contains("class-1"));
    }
}
