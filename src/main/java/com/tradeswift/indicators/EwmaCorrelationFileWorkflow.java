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

/** Date-join CSV workflow from signals_others/correlation.process_correlation_data. */
public final class EwmaCorrelationFileWorkflow {
 private EwmaCorrelationFileWorkflow(){}
 private record Table(List<CSVRecord> rows){}
 private static Table read(Path path)throws IOException{
  try(var parser=CSVParser.parse(path,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())){
   return new Table(List.copyOf(parser.getRecords()));
  }
 }
 private static double close(CSVRecord row) {
  String text = row.get("C");
  return text.isEmpty() ? Double.NaN : Double.parseDouble(text);
 }
 public static int process(Path leftPath,Path rightPath,Path output,int span)throws IOException{
  Table left=read(leftPath),right=read(rightPath);Map<String,List<CSVRecord>>byDate=new HashMap<>();for(CSVRecord r:right.rows())byDate.computeIfAbsent(r.get("date"),k->new ArrayList<>()).add(r);List<String>dates=new ArrayList<>();List<Double>close1=new ArrayList<>(),close2=new ArrayList<>();for(CSVRecord a:left.rows())for(CSVRecord b:byDate.getOrDefault(a.get("date"),List.of())){dates.add(a.get("date"));close1.add(close(a));close2.add(close(b));}
  double[] first=close1.stream().mapToDouble(Double::doubleValue).toArray(),second=close2.stream().mapToDouble(Double::doubleValue).toArray();double[] correlation=TechnicalIndicators.ewmaCorrelation(first,second,span);if(output.getParent()!=null)Files.createDirectories(output.getParent());try(var writer=Files.newBufferedWriter(output,StandardCharsets.UTF_8);var printer=new CSVPrinter(writer,CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())){printer.printRecord("date","Correlation");for(int i=0;i<dates.size();i++)printer.printRecord(dates.get(i),correlation[i]);}return dates.size();
 }
}
