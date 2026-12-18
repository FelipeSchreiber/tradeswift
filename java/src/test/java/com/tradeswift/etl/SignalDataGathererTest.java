package com.tradeswift.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignalDataGathererTest {
    @TempDir Path temp;

    @Test void selectsSignalFilesAndOuterJoinsOnNormalizedDate() throws Exception {
        Path input = Files.createDirectories(temp.resolve("input"));
        Path output = temp.resolve("out/di_x_data.csv");
        Files.writeString(input.resolve("x_di_alpha.csv"), "date,alpha_signal\n2025-01-01T14:00:00,1\n2025-01-02,0\n");
        Files.writeString(input.resolve("x_di_beta.csv"), "date,beta_signal\n2025-01-02,-1\n2025-01-03,1\n");
        Files.writeString(input.resolve("ignored.csv"), "date,other\n2025-01-01,9\n");
        var rows = SignalDataGatherer.gather(input, "_signal", Map.of("di", output), List.of("di"), List.of("generic"));
        assertEquals(1, rows.size());
        assertEquals(3, rows.getFirst().dates());
        assertEquals("date,x_di_alpha,x_di_beta", Files.readString(output).lines().findFirst().orElseThrow());
        assertEquals(4, Files.readString(output).lines().count());
    }
}
