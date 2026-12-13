package com.tradeswift.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataLakeTest {
    @TempDir Path temp;

    @Test void createsCategoryAndReturnsParquetAssetPath() throws Exception {
        var lake = new DataLake(temp.resolve("lake"));
        assertEquals(temp.resolve("lake/funds/cdi_data.parquet"), lake.getPath("funds", "cdi_data"));
        assertTrue(Files.isDirectory(temp.resolve("lake/funds")));
        assertEquals("DataLake(root=" + temp.resolve("lake") + ")", lake.toString());
    }

    @Test void clearRemovesContentsAndKeepsRoot() throws Exception {
        var lake = new DataLake(temp.resolve("lake"));
        Path asset = lake.getPath("funds", "unused");
        Files.writeString(asset, "data");
        lake.clear();
        assertTrue(Files.isDirectory(lake.root()));
        assertFalse(Files.exists(asset));
    }
}
