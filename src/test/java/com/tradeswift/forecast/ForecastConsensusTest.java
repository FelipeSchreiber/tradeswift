package com.tradeswift.forecast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;

class ForecastConsensusTest {
    @TempDir Path temp;

    @Test void alignsDatesCountsAvailablePredictionsAndWritesCompleteConsensusRows() throws Exception {
        Path di=temp.resolve("di.csv"), ibov=temp.resolve("ibov.csv"), usd=temp.resolve("usd.csv"), out=temp.resolve("out/consensus.csv");
        Files.writeString(di,"date,predicted\n2024-01-02,1\n2024-01-01,1\n");
        Files.writeString(ibov,"date,predicted\n2024-01-01,1\n2024-01-02,0\n");
        Files.writeString(usd,"date,predicted\n2024-01-01,1\n");
        var rows=ForecastConsensus.run(di,ibov,usd,out);
        assertEquals(2, rows.size());
        assertEquals("2024-01-01", rows.getFirst().date());
        assertEquals(3, rows.getFirst().count());
        assertEquals(1, rows.getFirst().signal());
        assertEquals(2, rows.get(1).count());
        assertEquals("date,count,sum,signal\n2024-01-01,3,3.0,1\n", Files.readString(out).replace("\r\n", "\n"));
    }

    @Test void countsLabelsButOnlyAddsNumericColumns() throws Exception {
        Path di=temp.resolve("di-extra.csv"), ibov=temp.resolve("ibov-extra.csv"), usd=temp.resolve("usd-extra.csv"), out=temp.resolve("out/extra.csv");
        Files.writeString(di,"date,predicted,auxiliary,label\n2024-01-01,NaN,1,counts\n2024-01-02,1,,\n");
        Files.writeString(ibov,"date,predicted\n2024-01-01,1\n");
        Files.writeString(usd,"date,predicted\n2024-01-01,1\n");
        Path history = temp.resolve("history.csv");
        var rows = ForecastConsensus.run(di, ibov, usd, out, history);
        assertEquals(4, rows.getFirst().count());
        assertEquals(3.0, rows.getFirst().sum());
        assertEquals("date,count,sum,signal\n", Files.readString(out).replace("\r\n", "\n"));
        assertEquals("date,count,sum\n2024-01-01,4,3.0\n2024-01-02,1,1.0\n",
                Files.readString(history).replace("\r\n", "\n"));
    }
}
