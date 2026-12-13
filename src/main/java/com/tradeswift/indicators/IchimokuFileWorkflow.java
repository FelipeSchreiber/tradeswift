package com.tradeswift.indicators;
import com.tradeswift.math.TechnicalIndicators;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** CSV workflow from technicals/ichimoku_cloud.process_price_data. */
public final class IchimokuFileWorkflow {
 private IchimokuFileWorkflow(){}
 public static int process(Path input,Path output)throws IOException{
  List<String> cols=new ArrayList<>();List<List<String>>rows=new ArrayList<>();try(var parser=CSVParser.parse(input,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())){cols.addAll(parser.getHeaderNames());for(String req:List.of("H","L","C"))if(!cols.contains(req))throw new IllegalArgumentException("Price CSV must contain "+req+" column: "+input);for(var r:parser){List<String>row=new ArrayList<>();for(String col:cols)row.add(r.get(col));rows.add(row);}}
  int hi=cols.indexOf("H"),li=cols.indexOf("L"),ci=cols.indexOf("C");double[]h=new double[rows.size()],l=new double[rows.size()],c=new double[rows.size()];for(int i=0;i<rows.size();i++){h[i]=Double.parseDouble(rows.get(i).get(hi));l[i]=Double.parseDouble(rows.get(i).get(li));c[i]=Double.parseDouble(rows.get(i).get(ci));}
  var r=TechnicalIndicators.ichimoku(h,l,c);int[] signal=TechnicalIndicators.ichimokuSignals(c,r.senkouA(),r.senkouB());cols.addAll(List.of("Tenkan-sen","Kijun-sen","senkou_span_a","senkou_span_b","chikou_span","S1","S2","S3","ichimoku_signal","signal"));if(output.getParent()!=null)Files.createDirectories(output.getParent());
  try(var writer=Files.newBufferedWriter(output,StandardCharsets.UTF_8);var printer=new CSVPrinter(writer,CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())){printer.printRecord(cols);for(int i=0;i<rows.size();i++){List<Object> row=new ArrayList<>(rows.get(i));row.add(r.tenkan()[i]);row.add(r.kijun()[i]);row.add(r.senkouA()[i]);row.add(r.senkouB()[i]);row.add(r.chikou()[i]);row.add(r.s1()[i]);row.add(r.s2()[i]);row.add(r.s3()[i]);row.add(r.score()[i]);row.add(i==0?"":(double)signal[i-1]);for(int j=0;j<row.size();j++)if(row.get(j) instanceof Double d&&!Double.isFinite(d))row.set(j,"");printer.printRecord(row);}}
  return rows.size();
 }
}
