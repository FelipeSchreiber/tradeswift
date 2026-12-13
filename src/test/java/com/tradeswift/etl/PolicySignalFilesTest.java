package com.tradeswift.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PolicySignalFilesTest {
    @TempDir Path temporaryDirectory;

    @Test void splitsCopomAndFomcIntoHeaderOnlySignalFiles() throws Exception {
        Path input = temporaryDirectory.resolve("policy.csv");
        Files.writeString(input, "date,unused,copom,fomc\n2024-01-01,x,1,0\n2024-02-01,y,0,-1\n");
        var output = PolicySignalFiles.split(input, temporaryDirectory.resolve("out"));
        assertEquals("date,signal\n2024-01-01,1\n2024-02-01,0\n", Files.readString(output.copom()));
        assertEquals("date,signal\n2024-01-01,0\n2024-02-01,-1\n", Files.readString(output.fomc()));
    }
}
