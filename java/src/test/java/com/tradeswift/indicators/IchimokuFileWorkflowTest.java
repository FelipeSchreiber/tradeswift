package com.tradeswift.indicators;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
class IchimokuFileWorkflowTest {
 @TempDir Path temp;
 @Test void writesShiftedCloudComponentsAndSignalsLikePandas()throws Exception{Path fixture=Path.of("tests/fixtures/ichimoku-workflow"),output=temp.resolve("ichimoku.csv");assertEquals(68,IchimokuFileWorkflow.process(fixture.resolve("prices.csv"),output));try(var ep=CSVParser.parse(fixture.resolve("signals-reference.csv"),StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build());var ap=CSVParser.parse(output,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build())){assertEquals(ep.getHeaderNames(),ap.getHeaderNames());var e=ep.getRecords();var a=ap.getRecords();assertEquals(e.size(),a.size());for(int i=0;i<e.size();i++)for(String col:ep.getHeaderNames()){String ev=e.get(i).get(col),av=a.get(i).get(col);if(ev.isEmpty())assertEquals("",av);else if(col.equals("date"))assertEquals(ev,av);else assertEquals(Double.parseDouble(ev),Double.parseDouble(av),1e-10);}}}
}
