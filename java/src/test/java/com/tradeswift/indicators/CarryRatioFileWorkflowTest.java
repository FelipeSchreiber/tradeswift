package com.tradeswift.indicators;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
class CarryRatioFileWorkflowTest {
 @TempDir Path temp;
 @Test void innerJoinsDuplicateDatesWithPandasCartesianOrder()throws Exception{Path f=Path.of("tests/fixtures/carry-ratio"),out=temp.resolve("carry.csv");assertEquals(6,CarryRatioFileWorkflow.process(f.resolve("cdi.csv"),f.resolve("volatility.csv"),out));try(var ep=CSVParser.parse(f.resolve("reference.csv"),StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build());var ap=CSVParser.parse(out,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build())){assertEquals(ep.getHeaderNames(),ap.getHeaderNames());var e=ep.getRecords();var a=ap.getRecords();assertEquals(e.size(),a.size());for(int i=0;i<e.size();i++){assertEquals(e.get(i).get("date"),a.get(i).get("date"));for(String col:new String[]{"Indicator","signal"})assertEquals(Double.parseDouble(e.get(i).get(col)),Double.parseDouble(a.get(i).get(col)),1e-12);}}}
}
