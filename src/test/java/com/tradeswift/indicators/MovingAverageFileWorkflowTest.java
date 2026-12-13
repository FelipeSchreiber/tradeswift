package com.tradeswift.indicators;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
class MovingAverageFileWorkflowTest {
    @TempDir Path temp;
    @Test void writesFourMovingAveragesAndPreservesTheDisabledSignalLikePandas() throws Exception {
        Path fixture=Path.of("tests/fixtures/moving-average-workflow"),output=temp.resolve("ma.csv");
        assertEquals(16,MovingAverageFileWorkflow.process(fixture.resolve("prices.csv"),output,2,4,3,6));
        try(var expected=CSVParser.parse(fixture.resolve("signals-reference.csv"),StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build());var actual=CSVParser.parse(output,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build())){
            assertEquals(expected.getHeaderNames(),actual.getHeaderNames());var e=expected.getRecords();var a=actual.getRecords();assertEquals(e.size(),a.size());
            for(int i=0;i<e.size();i++)for(String col:expected.getHeaderNames()){String ev=e.get(i).get(col),av=a.get(i).get(col);if(ev.isEmpty())assertEquals("",av);else if(col.equals("date"))assertEquals(ev,av);else assertEquals(Double.parseDouble(ev),Double.parseDouble(av),1e-11);}
        }
    }
}
