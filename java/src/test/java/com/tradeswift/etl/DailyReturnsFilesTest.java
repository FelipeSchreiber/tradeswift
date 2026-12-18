package com.tradeswift.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DailyReturnsFilesTest {
    @TempDir Path temp;

    @Test void readsCloseCsvForwardFillsMissingValuesAndWritesReturnCsv() throws Exception {
        Path input = temp.resolve("price.csv"), output = temp.resolve("out/returns.csv");
        Files.writeString(input, "date,O,H,L,C\n2025-01-01,1,1,1,100\n2025-01-02,1,1,1,110\n2025-01-03,1,1,1,\n2025-01-04,1,1,1,121\n");
        var rows = DailyReturnsFiles.run(input, output);
        assertEquals(3, rows.size());
        assertEquals("2025-01-02", rows.getFirst().date());
        assertEquals(.1, rows.getFirst().value(), 1e-12);
        assertEquals(0.0, rows.get(1).value(), 0.0);
        assertEquals("date,return", Files.readString(output).lines().findFirst().orElseThrow());
    }

    @Test void assetModeUsesPythonWrapperFileNames() throws Exception {
        Files.writeString(temp.resolve("price_data_ibov.csv"), "date,C\n2025-01-01,100\n2025-01-02,105\n");
        var rows = DailyReturnsFiles.runAsset(temp, "ibov");
        assertEquals(1, rows.size());
        assertTrue(Files.readString(temp.resolve("returns_data_ibov.csv")).contains("2025-01-02"));
    }
}
