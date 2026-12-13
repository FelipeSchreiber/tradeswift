package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeswift.math.BlackScholes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Path("/api/binance")
@Produces(MediaType.APPLICATION_JSON)
public class BinanceOptionsResource {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final HttpClient CLIENT=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private static volatile JsonNode cachedInfo;
    private static volatile long cacheTime;
    @ConfigProperty(name="tradeswift.binance.eapi",defaultValue="https://eapi.binance.com") String eapi;
    @ConfigProperty(name="tradeswift.binance.spot",defaultValue="https://api.binance.com") String spotApi;

    @GET @Path("/status")
    public Response status(){
        List<Map<String,Object>> services=new ArrayList<>();services.add(check("Binance · Spot API",spotApi+"/api/v3/ping",false));
        services.add(check("Binance · Options API (EAPI)",eapi+"/eapi/v1/ping",false));services.add(check("Binance · System Status",spotApi+"/sapi/v1/system/status",true));
        Map<String,Object> result=new LinkedHashMap<>();result.put("overall",services.stream().allMatch(s->Boolean.TRUE.equals(s.get("ok"))));result.put("services",services);result.put("time",System.currentTimeMillis());return Response.ok(result).build();
    }

    @GET @Path("/options/chain")
    public Response chain(@QueryParam("underlying") @DefaultValue("BTCUSDT") String underlying,
                          @QueryParam("n_expiries") @DefaultValue("14") int nExpiries,
                          @QueryParam("n_strikes") @DefaultValue("16") int nStrikes){
        try {
            JsonNode index=get(eapi+"/eapi/v1/index?underlying="+underlying);double spot=index.path("indexPrice").asDouble(Double.NaN);
            if(!Double.isFinite(spot))throw new IllegalStateException("indexPrice missing from EAPI");
            JsonNode info=exchangeInfo();JsonNode ticker=get(eapi+"/eapi/v1/ticker");Map<String,JsonNode> quotes=new TreeMap<>();if(ticker.isArray())for(JsonNode q:ticker)quotes.put(q.path("symbol").asText(),q);
            TreeMap<Long,TreeMap<Double,Map<String,String>>> byExpiry=new TreeMap<>();
            for(JsonNode symbol:info.path("optionSymbols")){if(!underlying.equals(symbol.path("underlying").asText()))continue;long expiry=symbol.path("expiryDate").asLong();if(expiry<System.currentTimeMillis())continue;double strike=symbol.path("strikePrice").asDouble(Double.NaN);if(!Double.isFinite(strike))continue;String side=symbol.path("side").asText();byExpiry.computeIfAbsent(expiry,k->new TreeMap<>()).computeIfAbsent(strike,k->new LinkedHashMap<>()).put(side,symbol.path("symbol").asText());}
            List<Map<String,Object>> expiries=new ArrayList<>();List<Map.Entry<Long,TreeMap<Double,Map<String,String>>>> expEntries=new ArrayList<>(byExpiry.entrySet());
            expEntries=expEntries.subList(0,sliceEnd(expEntries.size(),nExpiries));
            for(var expiry:expEntries){List<Double> strikes=new ArrayList<>(expiry.getValue().keySet());List<Double> selected=new ArrayList<>();List<Double> below=strikes.stream().filter(k->k<spot).toList();int belowStart=nStrikes>=0?Math.max(0,below.size()-nStrikes):Math.min(below.size(),-nStrikes);selected.addAll(below.subList(belowStart,below.size()));List<Double> above=strikes.stream().filter(k->k>=spot).toList();selected.addAll(above.subList(0,sliceEnd(above.size(),nStrikes)));List<Map<String,Object>> rows=new ArrayList<>();
                for(double strike:selected){Map<String,Object> row=new LinkedHashMap<>();row.put("strike",strike);row.put("atm",false);var symbols=expiry.getValue().get(strike);for(String side:List.of("CALL","PUT")){String key=side.toLowerCase(java.util.Locale.ROOT),symbol=symbols.get(side);JsonNode quote=symbol==null?null:quotes.get(symbol);Double bid=price(quote==null?null:quote.path("bidPrice")),ask=price(quote==null?null:quote.path("askPrice"));Map<String,Object> q=new LinkedHashMap<>();q.put("symbol",symbol);q.put("bid",bid);q.put("ask",ask);q.put("mid",bid!=null&&ask!=null?(bid+ask)/2:null);row.put(key,q);}rows.add(row);}
                if(!rows.isEmpty()){var atm=rows.stream().min(Comparator.comparingDouble(r->Math.abs(((Number)r.get("strike")).doubleValue()-spot))).orElseThrow();atm.put("atm",true);}
                Map<String,Object> item=new LinkedHashMap<>();item.put("expiry",expiry.getKey());item.put("expiry_label",Instant.ofEpochMilli(expiry.getKey()).atZone(ZoneOffset.UTC).toLocalDate().toString());item.put("rows",rows);expiries.add(item);
            }
            Map<String,Object> result=new LinkedHashMap<>();result.put("underlying",underlying);result.put("spot",spot);result.put("time",index.has("time")&&!index.get("time").isNull()?index.get("time").asLong():null);result.put("expiries",expiries);return Response.ok(result).build();
        }catch(Exception e){return Response.status(502).entity(Map.of("detail","Binance EAPI: "+e.getMessage())).build();}
    }

    @GET @Path("/options/surface")
    public Response surface(@QueryParam("underlying") @DefaultValue("BTCUSDT") String underlying){
        var response=chain(underlying,14,16);if(response.getStatus()!=200)return Response.status(502).entity(response.getEntity()).build();
        @SuppressWarnings("unchecked") Map<String,Object> chain=(Map<String,Object>)response.getEntity();double spot=((Number)chain.get("spot")).doubleValue();
        double now=chain.get("time") instanceof Number n?n.doubleValue():0;double yearMs=365.0*24*3600*1000;List<Map<String,Object>> points=new ArrayList<>();List<Slice> slices=new ArrayList<>();
        @SuppressWarnings("unchecked") List<Map<String,Object>> expiries=(List<Map<String,Object>>)chain.get("expiries");
        for(var expiry:expiries){double time=(((Number)expiry.get("expiry")).doubleValue()-now)/yearMs;if(time<1.0/365)continue;String tenor=(String)expiry.get("expiry_label");
            @SuppressWarnings("unchecked") List<Map<String,Object>> rows=(List<Map<String,Object>>)expiry.get("rows");List<Point> current=new ArrayList<>();
            for(var row:rows){double strike=((Number)row.get("strike")).doubleValue();String option=strike<spot?"put":"call";
                @SuppressWarnings("unchecked") Map<String,Object> quote=(Map<String,Object>)row.get(option);Object midObject=quote.get("mid");if(!(midObject instanceof Number))continue;double mid=((Number)midObject).doubleValue();if(!(mid>0))continue;
                double iv=BlackScholes.impliedVol(mid,spot,strike,time,0,0,option);if(!Double.isFinite(iv)||!(iv>0))continue;double k=Math.log(strike/spot);
                Map<String,Object> point=new LinkedHashMap<>();point.put("tenor",tenor);point.put("T",time);point.put("F",spot);point.put("k",round(k,6));point.put("K",round(strike,4));point.put("option",option);point.put("price",round(mid,5));point.put("iv",round(iv,6));points.add(point);current.add(new Point(k,iv));
            }
            current.sort(Comparator.comparingDouble(Point::k));if(current.size()>=3)slices.add(new Slice(tenor,time,current));
        }
        double min=slices.stream().flatMap(s->s.points().stream()).mapToDouble(Point::k).min().orElse(-.2),max=slices.stream().flatMap(s->s.points().stream()).mapToDouble(Point::k).max().orElse(.2);double[] grid=linspace(min,max,61);List<Double> ks=new ArrayList<>();for(double k:grid)ks.add(round(k,4));
        List<Double> times=new ArrayList<>();List<List<Double>> z=new ArrayList<>();List<String> tenors=new ArrayList<>();for(var slice:slices){times.add(slice.time());tenors.add(slice.tenor());List<Double> row=new ArrayList<>();for(double k:grid)row.add(interpolate(slice.points(),k));z.add(row);}
        Map<String,Object> out=new LinkedHashMap<>();out.put("underlying",underlying);out.put("spot",spot);out.put("ks",ks);out.put("Ts",times);out.put("z",z);out.put("tenors",tenors);out.put("points",points);return Response.ok(out).build();
    }

    private synchronized JsonNode exchangeInfo()throws Exception{long now=System.nanoTime();if(cachedInfo!=null&&now-cacheTime<Duration.ofSeconds(300).toNanos())return cachedInfo;cachedInfo=get(eapi+"/eapi/v1/exchangeInfo");cacheTime=now;return cachedInfo;}
    private Map<String,Object> check(String name,String url,boolean system){long start=System.nanoTime();try{JsonNode response=get(url);double latency=(System.nanoTime()-start)/1e6;boolean ok=system?response.path("status").asInt(-1)==0:true;Map<String,Object> item=new LinkedHashMap<>();item.put("service",name);item.put("ok",ok);item.put("latency_ms",system?null:Math.round(latency*10)/10.0);item.put("detail",system?response.path("msg").asText(""):"operacional");return item;}catch(Exception e){Map<String,Object> item=new LinkedHashMap<>();item.put("service",name);item.put("ok",false);item.put("latency_ms",null);item.put("detail",e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());return item;}}
    private static int sliceEnd(int size,int count){return count>=0?Math.min(size,count):Math.max(0,size+count);}
    private static JsonNode get(String url)throws Exception{var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12)).header("User-Agent","tradeswift").GET().build();var response=CLIENT.send(request,HttpResponse.BodyHandlers.ofString());if(response.statusCode()<200||response.statusCode()>=300)throw new IllegalStateException("HTTP "+response.statusCode()+" from "+url);return JSON.readTree(response.body());}
    private static Double price(JsonNode value){try{double v=value==null?Double.NaN:Double.parseDouble(value.asText());return v>0&&Double.isFinite(v)?v:null;}catch(Exception ignored){return null;}}
    private record Point(double k,double iv){}
    private record Slice(String tenor,double time,List<Point> points){}
    private static double interpolate(List<Point> points,double x){if(x<=points.getFirst().k())return points.getFirst().iv();if(x>=points.getLast().k())return points.getLast().iv();for(int i=1;i<points.size();i++)if(x<=points.get(i).k()){var a=points.get(i-1);var b=points.get(i);double w=(x-a.k())/(b.k()-a.k());return a.iv()*(1-w)+b.iv()*w;}return points.getLast().iv();}
    private static double[] linspace(double a,double b,int n){double[]out=new double[n];for(int i=0;i<n;i++)out[i]=i==n-1?b:a+(b-a)*i/(n-1);return out;}
    private static double round(double v,int scale){double factor=Math.pow(10,scale);return Math.rint(v*factor)/factor;}
}
