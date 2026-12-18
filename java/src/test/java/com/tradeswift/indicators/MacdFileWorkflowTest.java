package com.tradeswift.indicators;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MacdFileWorkflowTest {
    @TempDir Path temp;

    @Test void writesPandasMacdColumnsAndOneRowLaggedCrossoverSignals() throws Exception {
        Path fixture = Path.of("tests/fixtures/macd-workflow");
        Path output = temp.resolve("asset_macd_signals.csv");
        assertEquals(15, MacdFileWorkflow.process(fixture.resolve("prices.csv"), output, 3, 5, 2));
        try (var expected = CSVParser.parse(fixture.resolve("signals-reference.csv"), StandardCharsets.UTF_8, CSVFormat.DEFAULT.builder().setHeader().build());
             var actual = CSVParser.parse(output, StandardCharsets.UTF_8, CSVFormat.DEFAULT.builder().setHeader().build())) {
            assertEquals(expected.getHeaderNames(), actual.getHeaderNames());
            var e = expected.getRecords(); var a = actual.getRecords(); assertEquals(e.size(), a.size());
            for (int i = 0; i < e.size(); i++) {
                for (String column : expected.getHeaderNames()) {
                    if (column.equals("signal") && i == 0) { assertEquals("", a.get(i).get(column)); continue; }
                    if (List.of("date", "volume").contains(column) || column.equals("signal"))
                        assertEquals(e.get(i).get(column), a.get(i).get(column));
                    else assertEquals(Double.parseDouble(e.get(i).get(column)), Double.parseDouble(a.get(i).get(column)), 1e-12);
                }
            }
        }
    }
}
