package com.tradeswift.cvm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Joins IBOV tickers to CVM companies using the FCA registry and versioned overrides. */
public final class IbovTickerMapProcessor {
    private IbovTickerMapProcessor() {}
    private static final Pattern TICKER = Pattern.compile("^[A-Z0-9]{4}\\d{1,2}$");
    private static final List<String> FINANCIAL = List.of("bancos", "intermedia", "seguradoras", "arrendamento", "securitiza");
    private static final Map<String,String> ALIASES = Map.of(
            "Const. Civil, Mat. Const. e Decoração", "Construção Civil, Mat. Constr. e Decoração",
            "Máqs., Equip., Veíc. e Peças", "Máquinas, Equipamentos, Veículos e Peças");
    private static final List<String> COLUMNS = List.of("ticker","cd_cvm","cnpj","denom_cia","setor","setor_cvm","financeira","match_method");

    public static List<Map<String,String>> build(Path ibovDir, Path fcaDir, Path overrideFile) throws IOException {
        var compositionFiles = files(Path.of(ibovDir.toString(), "composition"), "ibov_decomposition_");
        if (compositionFiles.isEmpty()) throw new IOException("No IBOV composition snapshot found");
        var composition = read(compositionFiles.getLast(), StandardCharsets.UTF_8, ',');
        LinkedHashSet<String> tickers = new LinkedHashSet<>();
        for (var row : composition) tickers.add(row.getOrDefault("ticker", "").strip().toUpperCase(Locale.ROOT));

        var vmFiles = files(fcaDir, "fca_cia_aberta_valor_mobiliario_");
        var vmRows=readAll(vmFiles);
        vmRows.sort(Comparator.comparing(row->row.getOrDefault("Data_Referencia","")));
        Map<String,String> byTicker=new TreeMap<>(),byRoot=new LinkedHashMap<>();
        for (var row : vmRows) {
            String ticker=row.getOrDefault("Codigo_Negociacao", "").strip().toUpperCase(Locale.ROOT);
            if (TICKER.matcher(ticker).matches()) {
                byTicker.put(ticker,row.get("CNPJ_Companhia"));
                byRoot.put(ticker.substring(0,4),row.get("CNPJ_Companhia"));
            }
        }

        var general=readAll(files(fcaDir,"fca_cia_aberta_geral_"));
        general.sort(Comparator.comparing(row->row.getOrDefault("Data_Referencia","")));
        Map<String,Map<String,String>> byCnpj=new TreeMap<>(),byCvm=new TreeMap<>();
        for(var row:general){var normalized=new LinkedHashMap<>(row);String cvm=normalizeCode(row.get("Codigo_CVM"));normalized.put("cd_cvm",cvm);byCnpj.put(row.get("CNPJ_Companhia"),normalized);byCvm.put(cvm,normalized);}

        Map<String,String> overrides=new TreeMap<>();
        for(var row:read(overrideFile,StandardCharsets.UTF_8,',')) overrides.put(row.getOrDefault("ticker","").toUpperCase(Locale.ROOT),normalizeCode(row.get("cd_cvm")));
        List<Map<String,String>> out=new ArrayList<>();
        for(String ticker:tickers){Map<String,String> info=null;String method="";
            String override=overrides.get(ticker);
            if(override!=null&&byCvm.containsKey(override)){info=byCvm.get(override);method="override";}
            else if(byTicker.containsKey(ticker)&&byCnpj.containsKey(byTicker.get(ticker))){info=byCnpj.get(byTicker.get(ticker));method="fca";}
            else if(ticker.length()>=4&&byRoot.containsKey(ticker.substring(0,4))&&byCnpj.containsKey(byRoot.get(ticker.substring(0,4)))){info=byCnpj.get(byRoot.get(ticker.substring(0,4)));method="raiz";}
            Map<String,String> row=new LinkedHashMap<>();row.put("ticker",ticker);
            if(info!=null){String cvm=info.getOrDefault("cd_cvm","");String cnpj=info.getOrDefault("CNPJ_Companhia","");String sector=info.getOrDefault("Setor_Atividade","").strip();
                row.put("cd_cvm",cvm);row.put("cnpj",cnpj);row.put("denom_cia",info.getOrDefault("Nome_Empresarial","").strip());row.put("setor",cleanSector(sector));row.put("setor_cvm",sector);row.put("financeira",Boolean.toString(isFinancial(sector)));row.put("match_method",method);
            } else row.put("match_method","");out.add(row);
        }
        return List.copyOf(out);
    }

    public static Path write(Path ibovDir, Path fcaDir, Path overrideFile) throws IOException {
        var rows=build(ibovDir,fcaDir,overrideFile);Path out=Path.of(ibovDir.toString(),"processed","ibov_ticker_map.csv");Files.createDirectories(out.getParent());
        try(var writer=Files.newBufferedWriter(out,StandardCharsets.UTF_8);var printer=new CSVPrinter(writer,CSVFormat.DEFAULT.builder().setHeader(COLUMNS.toArray(String[]::new)).build())){
            for(var row:rows){List<String> values=new ArrayList<>();for(String column:COLUMNS)values.add(row.getOrDefault(column,""));printer.printRecord(values);}
        }return out;
    }
    public static void main(String[] args) throws Exception {
        Path lake=Path.of(System.getenv().getOrDefault("TRADESWIFT_DATA_LAKE","data_lake"));
        Path ibov=Path.of(System.getenv().getOrDefault("TRADESWIFT_IBOV_DIR",lake.resolve("b3/ibov").toString()));
        Path fca=lake.resolve("cvm/fca_cia_aberta");
        Path overrides=Path.of(System.getProperty("tradeswift.ibov.overrides","data/processors/ibov/ticker_overrides.csv"));
        System.out.println("ibov_ticker_map -> "+write(ibov,fca,overrides));
    }
    private static List<Path> files(Path dir,String prefix)throws IOException{if(!Files.isDirectory(dir))return List.of();try(var stream=Files.list(dir)){return stream.filter(p->p.getFileName().toString().startsWith(prefix)&&p.toString().endsWith(".csv")).sorted().toList();}}
    private static List<Map<String,String>> readAll(List<Path>paths)throws IOException{List<Map<String,String>>out=new ArrayList<>();for(Path p:paths)out.addAll(read(p,StandardCharsets.ISO_8859_1,';'));return out;}
    private static List<Map<String,String>> read(Path path,java.nio.charset.Charset charset,char delimiter)throws IOException{if(!Files.exists(path))return List.of();try(CSVParser parser=CSVParser.parse(path,charset,CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())){List<Map<String,String>>rows=new ArrayList<>();for(var row:parser)rows.add(row.toMap());return rows;}}
    private static String normalizeCode(String value){if(value==null)return "";String s=value.strip();try{return new java.math.BigInteger(s).toString();}catch(NumberFormatException ignored){return s;}}
    private static String cleanSector(String sector){String prefix="Emp. Adm. Part. - ";if(sector.startsWith(prefix))sector=sector.substring(prefix.length());return ALIASES.getOrDefault(sector,sector.isBlank()?"Sem setor":sector);}
    private static boolean isFinancial(String sector){String s=sector.toLowerCase(Locale.ROOT);return FINANCIAL.stream().anyMatch(s::contains);}
}
