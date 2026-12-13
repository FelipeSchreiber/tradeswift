package com.tradeswift.indicators;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
class AdxFileWorkflowTest {
 @TempDir Path temp;
 @Test void writesDirectionalIndexAndShiftedThresholdSignalsLikePandas()throws Exception{
  Path fixture=Path.of("tests/fixtures/adx-workflow"),output=temp.resolve("adx.csv");assertEquals(18,AdxFileWorkflow.process(fixture.resolve("prices.csv"),output,3,35));
  try(var eparser=CSVParser.parse(fixture.resolve("signals-reference.csv"),StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build());var aparser=CSVParser.parse(output,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build())){assertEquals(eparser.getHeaderNames(),aparser.getHeaderNames());var e=eparser.getRecords();var a=aparser.getRecords();assertEquals(e.size(),a.size());for(int i=0;i<e.size();i++)for(String col:eparser.getHeaderNames()){String ev=e.get(i).get(col),av=a.get(i).get(col);if(ev.isEmpty())assertEquals("",av);else if(col.equals("date"))assertEquals(ev,av);else assertEquals(Double.parseDouble(ev),Double.parseDouble(av),1e-9);}}
 }
}
