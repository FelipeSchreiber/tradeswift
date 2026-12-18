package com.tradeswift.indicators;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

class CorrelationDeterminantFilesTest {
    @TempDir Path temp;

    @Test void mergesDuplicateDatesCartesianAndWritesRollingDeterminants() throws Exception {
        Path input = Path.of("tests/fixtures/determinant-workflow");
        Path output = temp.resolve("out/rolling_determinant.csv");
        var rows = CorrelationDeterminantFiles.run(input, output, 2);
        assertEquals(10, rows.size());
        assertEquals("2024-01-01", rows.get(0).date());
        assertNull(rows.get(0).determinant());
        assertEquals("2024-01-02", rows.get(1).date());
        assertEquals(0.8975, rows.get(1).determinant(), 1e-14);
        assertEquals(0.8255, rows.get(4).determinant(), 1e-14);
        assertEquals(0.669, rows.get(9).determinant(), 1e-14);
        String csv = Files.readString(output);
        assertTrue(csv.startsWith("date,di_ibov,di_usdbrl,ibov_usdbrl,Rolling_Determinant\n2024-01-01,0.1,0.15,0.05,\n"));
        assertEquals(10, csv.lines().count() - 1);
        Path reference = input.resolve("rolling_determinant-reference.csv");
        try (var expected = CSVParser.parse(reference, StandardCharsets.UTF_8, CSVFormat.DEFAULT.builder().setHeader().build());
             var actual = CSVParser.parse(output, StandardCharsets.UTF_8, CSVFormat.DEFAULT.builder().setHeader().build())) {
            var expectedRows = expected.getRecords(); var actualRows = actual.getRecords();
            assertEquals(expectedRows.size(), actualRows.size());
            for (int i = 0; i < expectedRows.size(); i++) {
                assertEquals(expectedRows.get(i).get("date"), actualRows.get(i).get("date"));
                for (String column : java.util.List.of("di_ibov", "di_usdbrl", "ibov_usdbrl"))
                    assertEquals(Double.parseDouble(expectedRows.get(i).get(column)), Double.parseDouble(actualRows.get(i).get(column)), 1e-15);
                String expectedDet = expectedRows.get(i).get("Rolling_Determinant");
                String actualDet = actualRows.get(i).get("Rolling_Determinant");
                if (expectedDet.isEmpty()) assertTrue(actualDet.isEmpty());
                else assertEquals(Double.parseDouble(expectedDet), Double.parseDouble(actualDet), 1e-12);
            }
        }
    }

    @Test void rejectsZeroWindow() throws Exception {
        try { CorrelationDeterminantFiles.run(Path.of("tests/fixtures/determinant-workflow"), temp.resolve("out.csv"), 0); }
        catch (IllegalArgumentException ex) { assertEquals("window_size must be positive", ex.getMessage()); return; }
        throw new AssertionError("expected window validation");
    }
}
