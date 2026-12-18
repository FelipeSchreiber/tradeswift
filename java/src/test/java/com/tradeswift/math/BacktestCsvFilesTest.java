package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BacktestCsvFilesTest {
    @TempDir Path temp;

    @Test void readsFilesDropsAuxiliarySignalColumnsAndPreservesDuplicateJoinRows() throws Exception {
        Path prices = temp.resolve("prices.csv"), signals = temp.resolve("signals.csv");
        Files.writeString(prices, "date,C\n2024-01-01,100\n2024-01-02,110\n2024-01-02,120\n");
        Files.writeString(signals, "date,signal,C,returns\n2024-01-01,1,100,0\n2024-01-02,-1,110,0.1\n2024-01-02,0,110,0.1\n");
        var result = BacktestCsvFiles.run(prices, signals);
        assertEquals(4, result.size());
        assertEquals(1.0, result.getFirst().position());
        assertEquals(.1, result.getFirst().strategyReturn(), 1e-12);
        assertEquals(1.1, result.getLast().cumulativeReturn(), 1e-12);
        Path output = temp.resolve("results.csv"); BacktestCsvFiles.write(output, result);
        assertTrue(Files.readString(output).startsWith("date,C,position,Market_Return,strategy_Return,cumulative_Return"));
    }
}
