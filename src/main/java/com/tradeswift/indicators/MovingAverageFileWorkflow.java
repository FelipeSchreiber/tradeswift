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

/** CSV workflow from technicals/moving_average_cross.process_price_data. */
public final class MovingAverageFileWorkflow {
    private MovingAverageFileWorkflow() {}
    public static int process(Path input, Path output) throws IOException { return process(input,output,5,21,50,200); }
    public static int process(Path input,Path output,int fastShort,int slowShort,int fastLong,int slowLong)throws IOException{
        List<String> columns=new ArrayList<>();List<List<String>> records=new ArrayList<>();
        try(var parser=CSVParser.parse(input,StandardCharsets.UTF_8,CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())){
            columns.addAll(parser.getHeaderNames());if(!columns.contains("C"))throw new IllegalArgumentException("Price CSV must contain C column: "+input);
            for(var record:parser){List<String> row=new ArrayList<>();for(String column:columns)row.add(record.get(column));records.add(row);}
        }
        int ci=columns.indexOf("C");double[] close=new double[records.size()];for(int i=0;i<close.length;i++)close[i]=Double.parseDouble(records.get(i).get(ci));
        var shortPair=TechnicalIndicators.movingAverage(close,fastShort,slowShort);var longPair=TechnicalIndicators.movingAverage(close,fastLong,slowLong);
        List<String> added=List.of("fast_MA_"+fastShort,"slow_MA_"+slowShort,"fast_ma_signal","fast_MA_"+fastLong,"slow_MA_"+slowLong,"slow_ma_signal","signal");columns.addAll(added);
        if(output.getParent()!=null)Files.createDirectories(output.getParent());
        try(var writer=Files.newBufferedWriter(output,StandardCharsets.UTF_8);var printer=new CSVPrinter(writer,CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build())){
            printer.printRecord(columns);
            for(int i=0;i<records.size();i++){
                List<Object> row=new ArrayList<>(records.get(i));row.add(shortPair.fast()[i]);row.add(shortPair.slow()[i]);row.add(shortPair.difference()[i]);row.add(longPair.fast()[i]);row.add(longPair.slow()[i]);row.add(longPair.difference()[i]);row.add(i==0?"":0.0);
                for(int j=0;j<row.size();j++)if(row.get(j) instanceof Double d&&Double.isNaN(d))row.set(j,"");printer.printRecord(row);
            }
        }
        return records.size();
    }
}
