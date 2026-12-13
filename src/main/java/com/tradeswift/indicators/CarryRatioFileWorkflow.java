package com.tradeswift.indicators;
import com.tradeswift.math.TechnicalIndicators;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;

/** Inner-join CSV workflow from signals_others/carry_signal.py. */
public final class CarryRatioFileWorkflow {
 private CarryRatioFileWorkflow(){}
 private record Table(List<String> headers,List<CSVRecord> rows){}
 private static Table read(Path path)throws IOException{try(var p=CSVParser.parse(path,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())){return new Table(List.copyOf(p.getHeaderNames()),List.copyOf(p.getRecords()));}}
 public static int process(Path cdiPath,Path volatilityPath,Path output)throws IOException{
  Table cdi=read(cdiPath),vol=read(volatilityPath);for(String col:List.of("data","valor"))if(!cdi.headers().contains(col))throw new IllegalArgumentException("CDI CSV must contain "+col);for(String col:List.of("date","Volatility"))if(!vol.headers().contains(col))throw new IllegalArgumentException("Volatility CSV must contain "+col);
  Map<String,List<CSVRecord>> byDate=new HashMap<>();for(CSVRecord r:vol.rows())byDate.computeIfAbsent(r.get("date"),k->new ArrayList<>()).add(r);
  if(output.getParent()!=null)Files.createDirectories(output.getParent());int count=0;
  try(var writer=Files.newBufferedWriter(output,StandardCharsets.UTF_8);var printer=new CSVPrinter(writer,CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())){printer.printRecord("date","Indicator","signal");for(CSVRecord left:cdi.rows())for(CSVRecord right:byDate.getOrDefault(left.get("data"),List.of())){var values=TechnicalIndicators.carrySignal(new double[]{Double.parseDouble(left.get("valor"))},new double[]{Double.parseDouble(right.get("Volatility"))});printer.printRecord(right.get("date"),values.indicator()[0],values.signal()[0]);count++;}}
  return count;
 }
}
