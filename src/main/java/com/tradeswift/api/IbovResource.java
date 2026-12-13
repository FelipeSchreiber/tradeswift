package com.tradeswift.api;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Path("/api/ibov")
@Produces(MediaType.APPLICATION_JSON)
public class IbovResource {
    @ConfigProperty(name = "tradeswift.ibov.directory", defaultValue = "data_lake/b3/ibov")
    String ibovDirectory;
    @ConfigProperty(name = "tradeswift.valuation-credit.directory", defaultValue = "data_lake/cvm/balancos_cia_aberta/processed")
    String cvmDirectory;

    @GET
    @Path("/composition")
    public Response composition() throws IOException {
        var dir = java.nio.file.Path.of(ibovDirectory, "composition");
        if (!Files.isDirectory(dir)) return unavailable();
        List<java.nio.file.Path> files;
        try (var paths = Files.list(dir)) {
            files = paths.filter(path -> path.getFileName().toString().startsWith("ibov_decomposition_") && path.toString().endsWith(".csv")).sorted().toList();
        }
        if (files.isEmpty()) return unavailable();
        var file = files.getLast();
        String name = file.getFileName().toString();
        String date = name.matches(".*\\d{4}_\\d{2}_\\d{2}.*") ? name.replaceAll(".*(\\d{4})_(\\d{2})_(\\d{2}).*", "$1-$2-$3") : name.replaceFirst("\\.csv$", "");
        var rows = read(file);
        double total = rows.stream().mapToDouble(row -> parse(row.get("weight"))).sum();
        var mapRows = read(java.nio.file.Path.of(ibovDirectory, "processed", "ibov_ticker_map.csv"));
        Map<String, Map<String, String>> mappings = new TreeMap<>();
        for (var row : mapRows) mappings.put(row.get("ticker"), row);
        rows.sort(Comparator.comparingDouble((Map<String, String> row) -> parse(row.get("weight"))).reversed());
        List<Map<String, Object>> output = new ArrayList<>();
        for (var row : rows) {
            var mapped = mappings.getOrDefault(row.get("ticker"), Map.of());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ticker", row.get("ticker").strip().toUpperCase());
            result.put("weight", total == 0 ? null : parse(row.get("weight")) / total);
            result.put("position", parseNullable(row.get("position")));
            result.put("cd_cvm", mapped.get("cd_cvm")); result.put("denom_cia", mapped.get("denom_cia"));
            result.put("setor", mapped.get("setor")); result.put("financeira", Boolean.parseBoolean(mapped.getOrDefault("financeira", "false")));
            result.put("match_method", mapped.getOrDefault("match_method", "")); output.add(result);
        }
        return Response.ok(Map.of("date", date, "rows", output)).build();
    }

    @GET
    @Path("/analytics")
    public Response analytics() throws IOException {
        var dir = java.nio.file.Path.of(ibovDirectory, "composition");
        if (!Files.isDirectory(dir)) return unavailable();
        List<java.nio.file.Path> files;
        try (var paths = Files.list(dir)) {
            files = paths.filter(path -> path.getFileName().toString().startsWith("ibov_decomposition_") && path.toString().endsWith(".csv")).sorted().toList();
        }
        if (files.isEmpty()) return unavailable();
        var file = files.getLast(); String filename=file.getFileName().toString();
        String date=filename.matches(".*\\d{4}_\\d{2}_\\d{2}.*")?filename.replaceAll(".*(\\d{4})_(\\d{2})_(\\d{2}).*","$1-$2-$3"):filename.replaceFirst("\\.csv$","");
        var composition=read(file); double total=composition.stream().mapToDouble(row->parse(row.get("weight"))).sum();
        var tickerMap=read(java.nio.file.Path.of(ibovDirectory,"processed","ibov_ticker_map.csv"));
        Map<String,Map<String,String>> mappings=new TreeMap<>();for(var row:tickerMap)mappings.put(row.get("ticker"),row);
        Map<String,List<Map<String,Object>>> companiesByCode=new TreeMap<>();
        double matchedWeight=0;Map<String,Double> sectorWeights=new TreeMap<>();Map<String,Double> tickerWeights=new TreeMap<>();
        for(var row:composition){String ticker=row.getOrDefault("ticker","").strip().toUpperCase();double weight=total==0?0:parse(row.get("weight"))/total;tickerWeights.put(ticker,weight);
            var mapped=mappings.getOrDefault(ticker,Map.of());String code=mapped.get("cd_cvm");String sector=mapped.get("setor");
            sectorWeights.merge(sector==null||sector.isBlank()?"Sem associação":sector,weight,Double::sum);
            if(code!=null&&!code.isBlank()){matchedWeight+=weight;Map<String,Object> item=new LinkedHashMap<>();item.put("ticker",ticker);item.put("weight",weight);item.put("denom_cia",mapped.get("denom_cia"));item.put("setor",sector);item.put("financeira",Boolean.parseBoolean(mapped.getOrDefault("financeira","false")));companiesByCode.computeIfAbsent(code,ignored->new ArrayList<>()).add(item);}
        }
        List<Map<String,Object>> companyRows=companyRows(companiesByCode);
        Map<String,Double> companyWeights=new TreeMap<>();for(var row:companyRows)companyWeights.put((String)row.get("cd_cvm"),(Double)row.get("weight"));
        Map<String,Object> concentration=new LinkedHashMap<>();concentration.put("tickers",concentration(tickerWeights));concentration.put("empresas",companyWeights.isEmpty()?null:concentration(companyWeights));
        List<Map<String,Object>> sectors=new ArrayList<>();sectorWeights.entrySet().stream().sorted(Map.Entry.<String,Double>comparingByValue().reversed()).forEach(e->sectors.add(Map.of("setor",e.getKey(),"weight",e.getValue())));
        Map<String,Object> result=new LinkedHashMap<>();result.put("date",date);result.put("matched_weight",matchedWeight);result.put("concentracao",concentration);result.put("setores",sectors);result.put("look_through",lookThrough(companyRows));result.put("companies",companyRows);
        return Response.ok(result).build();
    }

    private List<Map<String,Object>> companyRows(Map<String,List<Map<String,Object>>> groups) throws IOException {
        var bpRows=read(java.nio.file.Path.of(cvmDirectory,"bp_timeseries.csv"));
        var dreRows=read(java.nio.file.Path.of(cvmDirectory,"dre_timeseries.csv"));
        Map<String,List<Map<String,String>>> bpByCode=groupRows(bpRows),dreByCode=groupRows(dreRows);
        Map<String,Map<String,Object>> bp=new TreeMap<>(),dre=new TreeMap<>();
        for(String code:groups.keySet()){
            var rows=bpByCode.getOrDefault(code,List.of());var totals=rows.stream().filter(r->"1".equals(r.get("cd_conta"))&&parseNullable(r.get("vl_reais"))!=null&&parse(r.get("vl_reais"))>0).toList();
            if(!totals.isEmpty()){
                String scope=latestScope(totals,"con"),date=totals.stream().filter(r->scope.equals(r.get("scope"))).map(r->r.get("dt_fim_exerc")).max(String::compareTo).orElse(null);
                var snap=rows.stream().filter(r->scope.equals(r.get("scope"))&&date.equals(r.get("dt_fim_exerc"))).toList();Map<String,Double> values=new TreeMap<>();for(var r:snap){Double v=parseNullable(r.get("vl_reais"));if(v!=null)values.put(r.get("cd_conta"),v);}
                double pl=snap.stream().filter(r->Boolean.parseBoolean(r.get("is_pl"))).map(r->parseNullable(r.get("vl_reais"))).filter(java.util.Objects::nonNull).findFirst().orElse(Double.NaN);
                double cash=values.getOrDefault("1.01.01",0.0)+values.getOrDefault("1.01.02",0.0),debt=values.getOrDefault("2.01.04",0.0)+values.getOrDefault("2.02.01",0.0);
                Map<String,Object> b=new LinkedHashMap<>();b.put("scope",scope);b.put("dt_balanco",date);b.put("ativo",values.get("1"));b.put("pl",Double.isFinite(pl)?pl:null);b.put("caixa",cash==0?null:cash);b.put("divida_bruta",debt==0?null:debt);bp.put(code,b);
            }
            var income=dreByCode.getOrDefault(code,List.of()).stream().filter(r->parseNullable(r.get("ltm"))!=null).toList();var snapshot=bp.get(code);
            if(snapshot!=null)income=income.stream().filter(r->r.get("dt_fim_exerc").compareTo((String)snapshot.get("dt_balanco"))<=0).toList();
            if(!income.isEmpty()){String prefer=snapshot==null?"con":(String)snapshot.get("scope"),scope=latestScope(income,prefer),date=income.stream().filter(r->scope.equals(r.get("scope"))).map(r->r.get("dt_fim_exerc")).max(String::compareTo).orElse(null);Map<String,Object>d=new LinkedHashMap<>();d.put("dt_dre",date);for(var r:income)if(scope.equals(r.get("scope"))&&date.equals(r.get("dt_fim_exerc")))d.put(r.get("item"),parseNullable(r.get("ltm")));dre.put(code,d);}
        }
        List<Map<String,Object>> out=new ArrayList<>();
        for(var e:groups.entrySet()){
            String code=e.getKey();var members=e.getValue();var b=bp.getOrDefault(code,Map.of());var d=dre.getOrDefault(code,Map.of());boolean fin=(Boolean)members.getFirst().get("financeira");
            Double assets=asDouble(b.get("ativo")),pl=asDouble(b.get("pl")),revenue=asDouble(d.get("receita")),ebit=asDouble(d.get("ebit")),da=asDouble(d.get("da")),profit=asDouble(d.get("lucro_liquido"));
            Double ebitda=ebit==null?null:ebit+(da==null?0:da),cash=asDouble(b.get("caixa")),debt=asDouble(b.get("divida_bruta")),netDebt=debt==null?null:debt-(cash==null?0:cash),liabilities=assets==null||pl==null?null:assets-pl;
            double weight=members.stream().mapToDouble(m->(Double)m.get("weight")).sum();List<String> tickers=members.stream().map(m->(String)m.get("ticker")).sorted().toList();String latest=bp.values().stream().map(x->(String)x.get("dt_balanco")).filter(java.util.Objects::nonNull).max(String::compareTo).orElse(null);String balance=(String)b.get("dt_balanco");boolean stale=false;try{stale=latest!=null&&balance!=null&&ChronoUnit.DAYS.between(LocalDate.parse(balance),LocalDate.parse(latest))>100;}catch(Exception ignored){}
            Map<String,Object> r=new LinkedHashMap<>();r.put("cd_cvm",code);r.put("denom_cia",members.getFirst().get("denom_cia"));r.put("tickers",tickers);r.put("setor",members.getFirst().get("setor"));r.put("financeira",fin);r.put("weight",weight);r.put("scope",b.get("scope"));r.put("dt_balanco",balance);r.put("dt_dre",d.get("dt_dre"));r.put("ativo",assets);r.put("pl",pl);r.put("receita_ltm",revenue);r.put("lucro_ltm",profit);r.put("roe",ratio(profit,pl,true));r.put("passivo_pl",ratio(liabilities,pl,true));r.put("ebitda_ltm",fin?null:ebitda);r.put("divida_bruta",fin?null:debt);r.put("divida_liquida",fin?null:netDebt);r.put("margem_ebitda",fin?null:ratio(ebitda,revenue,true));r.put("margem_liquida",fin?null:ratio(profit,revenue,true));r.put("dl_ebitda",fin?null:ratio(netDebt,ebitda,true));r.put("defasado",stale);out.add(r);
        }
        out.sort(Comparator.comparingDouble((Map<String,Object> r)->(Double)r.get("weight")).reversed());return out;
    }

    private static Map<String,List<Map<String,String>>> groupRows(List<Map<String,String>> rows){Map<String,List<Map<String,String>>> out=new TreeMap<>();for(var r:rows)out.computeIfAbsent(r.getOrDefault("cd_cvm",""),unused->new ArrayList<>()).add(r);return out;}
    private static String latestScope(List<Map<String,String>> rows,String prefer){Map<String,String> latest=new TreeMap<>();for(var r:rows)latest.merge(r.get("scope"),r.get("dt_fim_exerc"),(a,b)->a.compareTo(b)>=0?a:b);return latest.entrySet().stream().max(Comparator.<Map.Entry<String,String>,String>comparing(Map.Entry::getValue).thenComparing(e->e.getKey().equals(prefer))).orElseThrow().getKey();}
    private static Double ratio(Double a,Double b,boolean positive){return a==null||b==null||b==0||(positive&&b<0)?null:a/b;}
    private static Double asDouble(Object value){return value instanceof Number n?n.doubleValue():null;}
    private static Map<String,Object> concentration(Map<String,Double> values){List<Double>w=values.values().stream().sorted(Comparator.reverseOrder()).toList();double sum=w.stream().mapToDouble(Double::doubleValue).sum();List<Double>norm=w.stream().map(x->sum==0?0:x/sum).toList();double hhi=norm.stream().mapToDouble(x->x*x).sum();Map<String,Object>out=new LinkedHashMap<>();out.put("n",norm.size());out.put("top5",norm.stream().limit(5).mapToDouble(Double::doubleValue).sum());out.put("top10",norm.stream().limit(10).mapToDouble(Double::doubleValue).sum());out.put("hhi",hhi);out.put("n_efetivo",hhi==0?null:1/hhi);return out;}
    private static Map<String,Object> lookThrough(List<Map<String,Object>> companies){Map<String,Object> out=new LinkedHashMap<>();for(String group:List.of("todas","nao_financeiras","financeiras")){var members=companies.stream().filter(c->group.equals("todas")||Boolean.TRUE.equals(c.get("financeira"))==group.equals("financeiras")).toList();double total=members.stream().mapToDouble(c->(Double)c.get("weight")).sum();List<String>metrics=group.equals("nao_financeiras")?List.of("roe","passivo_pl","margem_ebitda","margem_liquida","dl_ebitda"):List.of("roe","passivo_pl");Map<String,Object> stats=new LinkedHashMap<>();for(String metric:metrics){var pairs=members.stream().filter(c->c.get(metric) instanceof Number).toList();if(pairs.isEmpty()){Map<String,Object> empty=new LinkedHashMap<>();empty.put("media",null);empty.put("mediana",null);empty.put("cobertura",0.0);stats.put(metric,empty);continue;}double wsum=pairs.stream().mapToDouble(c->(Double)c.get("weight")).sum();double mean=pairs.stream().mapToDouble(c->((Number)c.get(metric)).doubleValue()*(Double)c.get("weight")).sum()/wsum;var sorted=pairs.stream().sorted(Comparator.comparingDouble(c->((Number)c.get(metric)).doubleValue())).toList();double acc=0,median=0;for(var c:sorted){acc+=(Double)c.get("weight");if(acc>=wsum/2){median=((Number)c.get(metric)).doubleValue();break;}}stats.put(metric,Map.of("media",mean,"mediana",median,"cobertura",total==0?0:wsum/total));}out.put(group,Map.of("peso",total,"n",members.size(),"metrics",stats));}return out;}
    private static Double parseNullable(String value){try{double n=Double.parseDouble(value);return Double.isFinite(n)?n:null;}catch(Exception ignored){return null;}}
    private static Double ratio(Double a,Double b){return ratio(a,b,false);}

    private Response unavailable() { return Response.status(503).entity(Map.of("detail", "composição do IBOV não encontrada")).build(); }
    private static List<Map<String, String>> read(java.nio.file.Path path) throws IOException {
        if (!Files.exists(path)) return List.of();
        try (CSVParser parser = CSVParser.parse(path, StandardCharsets.UTF_8, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            var result = new ArrayList<Map<String, String>>(); for (var row : parser) result.add(row.toMap()); return result;
        }
    }
    private static double parse(String value) { try { return Double.parseDouble(value); } catch (RuntimeException e) { return 0; } }
    private static Double parseNullable(String value) { try { double n = Double.parseDouble(value); return Double.isFinite(n) ? n : null; } catch (RuntimeException e) { return null; } }
}
