package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeswift.cvm.CvmBalanceCollector;
import com.tradeswift.cvm.CvmBalanceCollectorPlan;
import com.tradeswift.cvm.CvmFcaCollector;
import com.tradeswift.cvm.CvmStatementProcessorCli;
import com.tradeswift.cvm.IbovTickerMapProcessor;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@jakarta.ws.rs.Path("/api/other-data")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class OtherDataResource {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Object LOCK=new Object();
    private static final Deque<String> LOG=new ArrayDeque<>();
    private static String state="idle",step=null,startedAt=null,finishedAt=null;
    private static Integer startYear=null,endYear=null,returncode=null,downloaded=null;
    @ConfigProperty(name="tradeswift.data-lake.directory",defaultValue="data_lake") String dataLake;
    @ConfigProperty(name="tradeswift.ibov.directory",defaultValue="data_lake/b3/ibov") String ibovDirectory;
    @ConfigProperty(name="tradeswift.ibov.overrides",defaultValue="data/processors/ibov/ticker_overrides.csv") String overrides;

    public static class PullRequest { public Integer years=5; }

    @GET @jakarta.ws.rs.Path("/cvm-balancos/status")
    public Response status() throws IOException {
        Path project=Path.of(".").toAbsolutePath().normalize(),raw=Path.of(dataLake,"cvm","balancos_cia_aberta");
        Map<String,Object> out=new LinkedHashMap<>();
        synchronized(LOCK){out.put("state",state);out.put("step",step);out.put("started_at",startedAt);out.put("finished_at",finishedAt);out.put("start_year",startYear);out.put("end_year",endYear);out.put("returncode",returncode);out.put("downloaded",downloaded);out.put("log",LOG.stream().skip(Math.max(0,LOG.size()-80)).toList());}
        out.put("disk_free_bytes",Files.getFileStore(project).getUsableSpace());out.put("last_sync",lastSync(raw.resolve("_manifest.json")));
        Map<String,Object> lake=new LinkedHashMap<>();for(String doc:List.of("DFP","ITR"))lake.put(doc,stats(raw.resolve(doc)));out.put("data_lake",lake);
        return Response.ok(out).build();
    }

    @GET @jakarta.ws.rs.Path("/cvm-balancos/plan")
    public Response plan(@QueryParam("years") @DefaultValue("5") String yearsText) throws IOException {
        var errors=new ArrayList<Map<String,Object>>();var years=QueryParameters.integer("years",yearsText,5,errors);
        if(years!=null&&(years.intValue()<1||years.intValue()>20)){boolean low=years.intValue()<1;EvaluationResource.error(errors,low?"greater_than_equal":"less_than_equal",List.of("query","years"),low?"Input should be greater than or equal to 1":"Input should be less than or equal to 20",yearsText,Map.of(low?"ge":"le",low?1:20));}
        if(!errors.isEmpty())return Response.status(422).entity(Map.of("detail",errors)).build();
        int end=Year.now().getValue(),start=end-years.intValue()+1;Path raw=Path.of(dataLake,"cvm","balancos_cia_aberta");
        try {
            var result=CvmBalanceCollector.run(List.of("DFP","ITR"),java.net.URI.create("https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC"),raw,start,end,List.of("BPA","BPP","DRE","DVA"),List.of("con","ind"),end,2,false,true,HttpClient.newHttpClient());
            List<Map<String,Object>> rows=new ArrayList<>();int todo=0;long bytes=0;
            for(var row:result.plan()){Map<String,Object> item=new LinkedHashMap<>();item.put("doc",row.doc());item.put("year",row.year());item.put("decision",row.decision());item.put("download",row.download());item.put("reason",row.reason());item.put("zip_bytes",row.zipBytes());rows.add(item);if(row.download()){todo++;if(row.zipBytes()!=null)bytes+=row.zipBytes();}}
            return Response.ok(Map.of("start_year",start,"end_year",end,"refresh_years",2,"rows",rows,"n_download",todo,"n_up_to_date",rows.size()-todo,"download_bytes",bytes,"disk_free_bytes",Files.getFileStore(Path.of(".")).getUsableSpace())).build();
        }catch(InterruptedException e){Thread.currentThread().interrupt();return Response.status(502).entity(Map.of("detail","CVM planning request interrupted")).build();}
        catch(Exception e){return Response.status(502).entity(Map.of("detail",e.getMessage()==null?"CVM planning failed":e.getMessage())).build();}
    }

    @POST @jakarta.ws.rs.Path("/cvm-balancos/pull")
    public Response pull(PullRequest request) throws IOException {
        int years=request==null||request.years==null?5:request.years;
        if(years<1||years>20){
            Map<String,Object> error=new LinkedHashMap<>();error.put("type",years<1?"greater_than_equal":"less_than_equal");
            error.put("loc",List.of("body","years"));error.put("msg",years<1?"Input should be greater than or equal to 1":"Input should be less than or equal to 20");
            error.put("input",years);error.put("ctx",Map.of(years<1?"ge":"le",years<1?1:20));
            return Response.status(422).entity(Map.of("detail",List.of(error))).build();
        }
        synchronized(LOCK){if(state.equals("running"))return Response.status(409).entity(Map.of("detail","Já existe uma coleta em andamento.")).build();int end=Year.now().getValue();startYear=end-years+1;endYear=end;state="running";step="coleta";startedAt=LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));finishedAt=null;returncode=null;downloaded=null;LOG.clear();append("Iniciando coleta CVM de "+startYear+" a "+endYear);}
        Thread worker=new Thread(()->runPull(years),"cvm-balance-pull");worker.setDaemon(true);worker.start();return status();
    }

    private void runPull(int years){Path raw=Path.of(dataLake,"cvm","balancos_cia_aberta"),processed=raw.resolve("processed"),fca=Path.of(dataLake,"cvm","fca_cia_aberta");int rc=0;
        try{
            int end=Year.now().getValue();setStep("coleta");var result=CvmBalanceCollector.run(List.of("DFP","ITR"),java.net.URI.create("https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC"),raw,end-years+1,end,List.of("BPA","BPP","DRE","DVA"),List.of("con","ind"),end,2,false,false,HttpClient.newHttpClient());
            synchronized(LOCK){downloaded=result.downloaded();}
            if(result.downloaded()>0){setStep("processamento");CvmStatementProcessorCli.balance(new String[]{raw.toString(),processed.toString()});setStep("dre");CvmStatementProcessorCli.income(new String[]{raw.toString(),processed.toString()});setStep("fca");CvmFcaCollector.download(2,end,fca,HttpClient.newHttpClient());setStep("ticker_map");IbovTickerMapProcessor.write(Path.of(ibovDirectory),fca,Path.of(overrides));}
            else append("Nada novo baixado; reprocessamento pulado.");
        }catch(Exception e){rc=1;append("ERRO: "+e.getMessage());}
        synchronized(LOCK){returncode=rc;state=rc==0?"done":"error";step=null;finishedAt=LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));}
    }
    private static void setStep(String value){synchronized(LOCK){step=value;append("Etapa: "+value);}}
    private static void append(String value){synchronized(LOCK){if(LOG.size()==400)LOG.removeFirst();LOG.addLast(value);}}
    private static Map<String,Object> stats(Path dir)throws IOException{long count=0,bytes=0;if(Files.isDirectory(dir))try(var files=Files.list(dir)){for(Path p:files.filter(f->f.toString().endsWith(".csv")).toList()){count++;bytes+=Files.size(p);}}return Map.of("files",count,"bytes",bytes);}
    private static String lastSync(Path manifest)throws IOException{if(!Files.exists(manifest))return null;JsonNode root=JSON.readTree(manifest.toFile());String latest=null;var docs=root.fields();while(docs.hasNext()){var years=docs.next().getValue().fields();while(years.hasNext()){JsonNode date=years.next().getValue().get("downloaded_at");if(date!=null&&date.isTextual()&&(latest==null||date.asText().compareTo(latest)>0))latest=date.asText();}}return latest;}
}
