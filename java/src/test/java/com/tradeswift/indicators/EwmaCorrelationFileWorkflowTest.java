package com.tradeswift.indicators;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
class EwmaCorrelationFileWorkflowTest {
 @TempDir Path temp;
 @Test void mergesDatesAndMatchesPandasEwmaCorrelationFixture()throws Exception{Path f=Path.of("tests/fixtures/ewma-correlation-workflow"),out=temp.resolve("corr.csv");assertEquals(8,EwmaCorrelationFileWorkflow.process(f.resolve("left.csv"),f.resolve("right.csv"),out,3));try(var ep=CSVParser.parse(f.resolve("reference.csv"),StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build());var ap=CSVParser.parse(out,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().build())){assertEquals(ep.getHeaderNames(),ap.getHeaderNames());var e=ep.getRecords();var a=ap.getRecords();assertEquals(e.size(),a.size());for(int i=0;i<e.size();i++){assertEquals(e.get(i).get("date"),a.get(i).get("date"));assertEquals(Double.parseDouble(e.get(i).get("Correlation")),Double.parseDouble(a.get(i).get("Correlation")),1e-9);}}}
}
